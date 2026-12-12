package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.UiHandle;
import dev.danielstephenson.arbor.api.UiScreen;
import dev.danielstephenson.arbor.api.UiState;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Screens made from a declarative {@link UiScreen} tree (milestone U1a). Shown with the same generated
 * {@code ArborModScreen} subclass as {@link ClientScreens}; {@link #init} builds the widgets on every open and
 * resize, by reflection, from the tree (game names from javap on the 26.3 client jar):
 * <ul>
 * <li>column / row: {@code LinearLayout.vertical()/horizontal()}, {@code spacing(int)}, {@code addChild(T)},
 *     {@code defaultCellSetting().alignHorizontallyCenter()/alignVerticallyMiddle()};</li>
 * <li>grid: {@code GridLayout()}, {@code spacing(int)}, {@code addChild(T, row, col)};</li>
 * <li>frame: {@code FrameLayout()}, {@code setMinDimensions(int, int)}, {@code addChild(T)};</li>
 * <li>label: {@code StringWidget(x, y, w, h, Component, Font)}; button: {@code Button.builder(Component, OnPress)};
 *     text field: {@code EditBox(Font, x, y, w, h, Component)} with {@code setHint}, {@code setResponder};
 *     spacer: {@code SpacerElement(w, h)};</li>
 * <li>a tree taller than the window goes in {@code ScrollableLayout(Minecraft, Layout, maxHeight)}.</li>
 * </ul>
 */
final class UiScreens {
    private static final int SPACING = 4;
    private static final int DEFAULT_BUTTON_WIDTH = 150;
    private static final int FIELD_HEIGHT = 20;

    private final ClientScreens base;
    private final Map<Object, Session> sessions = Collections.synchronizedMap(new WeakHashMap<>());

    UiScreens(ClientScreens base) {
        this.base = base;
    }

    /** One open (or about to open) UI screen. */
    private final class Session implements UiHandle, UiState {
        final UiScreen spec;
        final Function<Object, Client> clients;
        final Consumer<Runnable> onClientThread;
        final Object minecraft;
        volatile Node root;
        private volatile java.lang.ref.WeakReference<Object> screenRef = new java.lang.ref.WeakReference<>(null);
        final Map<String, String> values = new LinkedHashMap<>();
        final Map<String, Object> boxes = new LinkedHashMap<>();
        boolean quiet;

        Session(UiScreen spec, Object minecraft, Function<Object, Client> clients, Consumer<Runnable> onClientThread) {
            this.spec = spec;
            this.root = spec.root();
            this.minecraft = minecraft;
            this.clients = clients;
            this.onClientThread = onClientThread;
            fill(root);
        }

        private void fill(Node n) {
            if (n.kind() == Node.Kind.TEXT_FIELD) {
                values.putIfAbsent(n.id(), n.text());
            }
            n.children().forEach(this::fill);
        }

        Object screen() {
            return screenRef.get();
        }

        Client client() {
            return clients == null ? null : clients.apply(screen());
        }

        @Override public UiState state() { return this; }

        @Override public String text(String id) {
            String v = values.get(id);
            if (v == null) {
                throw new IllegalArgumentException("no text field with id " + id);
            }
            return v;
        }

        @Override public void set(String id, String value) {
            if (!values.containsKey(id) || value == null) {
                throw new IllegalArgumentException("no text field with id " + id + " (or null value)");
            }
            Object box = boxes.get(id);
            if (box == null) {
                values.put(id, value);
                return;
            }
            // setValue fires the box's responder, which stores the value and runs the change handler
            GameAccess.unchecked("EditBox.setValue", () -> Reflect.call(box, "setValue", value));
        }

        @Override public Map<String, String> snapshot() { return new LinkedHashMap<>(values); }

        @Override public void replaceRoot(Node newRoot) {
            UiScreen.validate(newRoot);
            onClientThread.accept(() -> {
                root = newRoot;
                fill(newRoot);
                Object s = screen();
                if (s != null && isCurrent(s)) {
                    GameAccess.unchecked("Screen.rebuildWidgets", () -> {
                        ClientScreens.protectedMethod(s.getClass(), "rebuildWidgets", 0).invoke(s);
                        return null;
                    });
                }
            });
        }

        @Override public void close() {
            onClientThread.accept(() -> base.close(minecraft));
        }

        private boolean isCurrent(Object s) {
            return GameAccess.unchecked("current screen", () -> Reflect.call(Facades.field(minecraft, "gui"), "screen")) == s;
        }
    }

    /** Opens {@code spec} (client thread, or queued by {@code onClientThread}); the handle works right away. */
    UiHandle open(Object minecraft, UiScreen spec, Function<Object, Client> clients, Consumer<Runnable> onClientThread) {
        Session session = new Session(spec, minecraft, clients, onClientThread);
        onClientThread.accept(() -> GameAccess.unchecked("open UI screen", () -> {
            Object screen = base.newScreen(minecraft, spec.title());
            session.screenRef = new java.lang.ref.WeakReference<>(screen);
            sessions.put(screen, session);
            base.show(minecraft, screen);
            return null;
        }));
        return session;
    }

    /** Whether {@code screen} is one of ours. */
    boolean owns(Object screen) {
        return sessions.containsKey(screen);
    }

    /** Hook {@code screen_init}: fills the screen; false when it is not a UI screen. */
    boolean init(Object screen) {
        Session s = sessions.get(screen);
        if (s == null) {
            return false;
        }
        try {
            build(screen, s);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not build UI screen " + s.spec.title() + ": " + e);
        }
        return true;
    }

    private void build(Object screen, Session s) throws ReflectiveOperationException {
        Ctx c = new Ctx(screen, s);
        s.boxes.clear();
        int width = (Integer) Facades.field(screen, "width");
        int height = (Integer) Facades.field(screen, "height");
        Object outer = Reflect.call(c.linear, "vertical");
        Reflect.call(outer, "spacing", 8);
        Reflect.call(Reflect.call(outer, "defaultCellSetting"), "alignHorizontallyCenter");
        Object title = Reflect.create(c.stringWidget, 0, 0, (Integer) Reflect.call(c.font, "width", s.spec.title()), c.lineHeight,
                c.literal(s.spec.title()), c.font);
        Reflect.call(outer, "addChild", title);
        Reflect.call(outer, "addChild", element(c, s.root));
        Reflect.call(outer, "arrangeElements");
        int h = (Integer) Reflect.call(outer, "getHeight");
        Object top = outer;
        int y = Math.max(8, (height - h) / 2);
        if (h > height - 16) {
            Class<?> scrollType = Reflect.gameClass(screen, "net.minecraft.client.gui.components.ScrollableLayout");
            Class<?> layoutType = Reflect.gameClass(screen, "net.minecraft.client.gui.layouts.Layout");
            top = Reflect.create(scrollType, Facades.field(screen, "minecraft"), layoutType.cast(outer), height - 16);
            Reflect.call(top, "arrangeElements");
            y = 8;
            ModLoader.log("UI screen " + s.spec.title() + " scrolls: " + h + " px in " + (height - 16) + " px");
        }
        Reflect.call(top, "setX", (width - (Integer) Reflect.call(top, "getWidth")) / 2);
        Reflect.call(top, "setY", y);
        Method add = ClientScreens.protectedMethod(screen.getClass(), "addRenderableWidget", 1);
        Reflect.call(top, "visitWidgets", (Consumer<Object>) w -> {
            try {
                add.invoke(screen, w);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** What building one tree needs, looked up once. */
    private final class Ctx {
        final Session session;
        final Object screen;
        final Object font;
        final int lineHeight;
        final int screenWidth;
        final int screenHeight;
        final Class<?> component;
        final Class<?> stringWidget;
        final Class<?> editBox;
        final Class<?> linear;
        final Class<?> grid;
        final Class<?> frame;
        final Class<?> spacer;
        final ClassLoader loader;

        Ctx(Object screen, Session session) throws ClassNotFoundException {
            this.session = session;
            this.screen = screen;
            this.font = Facades.field(screen, "font");
            this.lineHeight = (Integer) Facades.field(font, "lineHeight");
            this.screenWidth = (Integer) Facades.field(screen, "width");
            this.screenHeight = (Integer) Facades.field(screen, "height");
            this.loader = screen.getClass().getClassLoader();
            this.component = Class.forName("net.minecraft.network.chat.Component", false, loader);
            this.stringWidget = Class.forName("net.minecraft.client.gui.components.StringWidget", false, loader);
            this.editBox = Class.forName("net.minecraft.client.gui.components.EditBox", false, loader);
            this.linear = Class.forName("net.minecraft.client.gui.layouts.LinearLayout", false, loader);
            this.grid = Class.forName("net.minecraft.client.gui.layouts.GridLayout", false, loader);
            this.frame = Class.forName("net.minecraft.client.gui.layouts.FrameLayout", false, loader);
            this.spacer = Class.forName("net.minecraft.client.gui.layouts.SpacerElement", false, loader);
        }

        Object literal(String text) throws ReflectiveOperationException {
            return Reflect.call(component, "literal", text);
        }
    }

    /** One tree node as a game LayoutElement (a widget, or a layout holding more). */
    private Object element(Ctx c, Node n) throws ReflectiveOperationException {
        switch (n.kind()) {
            case COLUMN, ROW -> {
                Object layout = Reflect.call(c.linear, n.kind() == Node.Kind.COLUMN ? "vertical" : "horizontal");
                Reflect.call(layout, "spacing", SPACING);
                Object cell = Reflect.call(layout, "defaultCellSetting");
                if (n.kind() == Node.Kind.COLUMN) {
                    Reflect.call(cell, "alignHorizontallyCenter");
                } else {
                    Reflect.call(cell, "alignVerticallyMiddle");
                }
                for (Node child : n.children()) {
                    Reflect.call(layout, "addChild", element(c, child));
                }
                return layout;
            }
            case GRID -> {
                Object layout = Reflect.create(c.grid);
                Reflect.call(layout, "spacing", SPACING);
                Reflect.call(Reflect.call(layout, "defaultCellSetting"), "alignHorizontallyCenter");
                int i = 0;
                for (Node child : n.children()) {
                    Reflect.call(layout, "addChild", element(c, child), i / n.columns(), i % n.columns());
                    i++;
                }
                return layout;
            }
            case FRAME -> {
                Object layout = Reflect.create(c.frame);
                Reflect.call(layout, "setMinDimensions", n.width() > 0 ? n.width() : c.screenWidth,
                        n.height() > 0 ? n.height() : c.screenHeight);
                for (Node child : n.children()) {
                    Reflect.call(layout, "addChild", element(c, child));
                }
                return layout;
            }
            case LABEL -> {
                int w = Math.max(1, (Integer) Reflect.call(c.font, "width", n.text()));
                return Reflect.create(c.stringWidget, 0, 0, w, c.lineHeight, c.literal(n.text()), c.font);
            }
            case BUTTON -> {
                Session s = c.session;
                String id = n.id();
                return ClientScreens.button(c.screen, n.text(), 0, 0, n.width() > 0 ? n.width() : DEFAULT_BUTTON_WIDTH,
                        n.height() > 0 ? n.height() : FIELD_HEIGHT, () -> fire(s, s.spec.clickHandler(id), "click " + id));
            }
            case TEXT_FIELD -> {
                Session s = c.session;
                String id = n.id();
                Object box = Reflect.create(c.editBox, c.font, 0, 0, n.width() > 0 ? n.width() : DEFAULT_BUTTON_WIDTH,
                        n.height() > 0 ? n.height() : FIELD_HEIGHT, c.literal(n.id()));
                Reflect.call(box, "setMaxLength", dev.danielstephenson.arbor.api.UiLimits.MAX_FIELD_VALUE);
                Reflect.call(box, "setValue", s.values.getOrDefault(id, n.text()));
                if (!n.hint().isEmpty()) {
                    Reflect.call(box, "setHint", c.literal(n.hint()));
                }
                Reflect.call(box, "setResponder", (Consumer<String>) v -> {
                    s.values.put(id, v);
                    fire(s, s.spec.changeHandler(id), "change " + id);
                });
                s.boxes.put(id, box);
                return box;
            }
            case SPACER -> {
                return Reflect.create(c.spacer, n.width(), n.height());
            }
            default -> throw new IllegalStateException("unknown node kind " + n.kind());
        }
    }

    private static void fire(Session s, BiConsumer<Client, UiState> handler, String what) {
        if (handler == null) {
            return;
        }
        try {
            handler.accept(s.client(), s);
        } catch (Throwable t) {
            ModLoader.log("UI handler (" + what + ") of " + s.spec.title() + " failed: " + t);
        }
    }

    /** Test hook: the widget ids of a tree in order. */
    static List<String> ids(Node root) {
        return new ArrayList<>(UiScreen.validate(root).keySet());
    }
}
