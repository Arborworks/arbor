package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.UiHandle;
import dev.danielstephenson.arbor.api.UiLimits;
import dev.danielstephenson.arbor.api.UiScreen;
import dev.danielstephenson.arbor.api.UiState;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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
 * <li>slider: a generated {@code ArborSlider extends AbstractSliderButton} (see {@code SliderClassGenerator});
 *     toggle: {@code Checkbox.builder(Component, Font).selected(boolean).onValueChange(OnValueChange).build()};
 *     cycle: {@code CycleButton.builder(Function, T).withValues(Collection).create(x, y, w, h, Component, OnValueChange)};
 *     item icon: {@code ItemDisplayWidget(Minecraft, x, y, w, h, Component, ItemStack, boolean, boolean)};</li>
 * <li>tabs and list are built from plain buttons (a strip of tab buttons above the selected tab's content, one button per
 *     list row with the selected row marked): the game's {@code Tab}, {@code TabManager} and {@code ObjectSelectionList}
 *     are abstract and heavy for what a declarative tree needs;</li>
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
        /** Every id-carrying node of the current tree, by id (tab content included). */
        final Map<String, Node> nodes = new LinkedHashMap<>();

        Session(UiScreen spec, Object minecraft, Function<Object, Client> clients, Consumer<Runnable> onClientThread) {
            this.spec = spec;
            this.root = spec.root();
            this.minecraft = minecraft;
            this.clients = clients;
            this.onClientThread = onClientThread;
            fill(root);
        }

        /** Reads the tree: remembers its nodes and gives every stateful widget its initial value (kept values stay when valid). */
        private void fill(Node root) {
            nodes.clear();
            walk(root);
        }

        private void walk(Node n) {
            if (n.hasId()) {
                nodes.put(n.id(), n);
                String initial = initial(n);
                String kept = values.get(n.id());
                if (initial != null && (kept == null || !valid(n, kept))) {
                    values.put(n.id(), initial);
                }
            }
            n.children().forEach(this::walk);
        }

        private String initial(Node n) {
            return switch (n.kind()) {
                case TEXT_FIELD -> n.text();
                case SLIDER -> formatNumber(snap(n, n.value()));
                case TOGGLE -> n.selected() == 1 ? "true" : "false";
                case CYCLE -> n.options().get(n.selected());
                case LIST -> n.selected() < 0 ? "" : n.keys().get(n.selected());
                case TABS -> n.keys().get(0);
                default -> null;
            };
        }

        private boolean valid(Node n, String v) {
            return switch (n.kind()) {
                case CYCLE -> n.options().contains(v);
                case LIST -> v.isEmpty() || n.keys().contains(v);
                case TABS -> n.keys().contains(v);
                default -> true;
            };
        }

        /** Rebuilds the widgets of the open screen (client thread), so they show the current values. */
        void refresh() {
            onClientThread.accept(() -> {
                Object s = screen();
                if (s != null && isCurrent(s)) {
                    GameAccess.unchecked("Screen.rebuildWidgets", () -> {
                        ClientScreens.protectedMethod(s.getClass(), "rebuildWidgets", 0).invoke(s);
                        return null;
                    });
                }
            });
        }

        private Node node(String id, Node.Kind... kinds) {
            Node n = nodes.get(id);
            if (n != null) {
                for (Node.Kind k : kinds) {
                    if (n.kind() == k) {
                        return n;
                    }
                }
            }
            throw new IllegalArgumentException("no " + java.util.Arrays.stream(kinds).map(k -> k.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '))
                    .collect(java.util.stream.Collectors.joining(" or ")) + " with id " + id);
        }

        private void changed(String id, String value) {
            values.put(id, value);
            fire(this, spec.changeHandler(id), "change " + id);
            refresh();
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

        @Override public boolean flag(String id) {
            node(id, Node.Kind.TOGGLE);
            return Boolean.parseBoolean(values.get(id));
        }

        @Override public int index(String id) {
            Node n = node(id, Node.Kind.CYCLE, Node.Kind.LIST, Node.Kind.TABS);
            String v = values.get(id);
            return n.kind() == Node.Kind.CYCLE ? n.options().indexOf(v) : n.keys().indexOf(v);
        }

        @Override public void setNumber(String id, double value) {
            Node n = node(id, Node.Kind.SLIDER);
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("slider value is not finite");
            }
            changed(id, formatNumber(snap(n, value)));
        }

        @Override public void setFlag(String id, boolean value) {
            node(id, Node.Kind.TOGGLE);
            changed(id, Boolean.toString(value));
        }

        @Override public void setIndex(String id, int index) {
            Node n = node(id, Node.Kind.CYCLE, Node.Kind.LIST, Node.Kind.TABS);
            List<String> choices = n.kind() == Node.Kind.CYCLE ? n.options() : n.keys();
            if (index < (n.kind() == Node.Kind.LIST ? -1 : 0) || index >= choices.size()) {
                throw new IllegalArgumentException("index " + index + " outside the choices of " + id);
            }
            changed(id, index < 0 ? "" : choices.get(index));
        }

        @Override public void set(String id, String value) {
            if (value == null || nodes.get(id) == null || nodes.get(id).kind() != Node.Kind.TEXT_FIELD) {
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
                refresh();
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
        final Class<?> checkbox;
        final Class<?> cycleButton;
        final Class<?> itemDisplay;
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
            this.checkbox = Class.forName("net.minecraft.client.gui.components.Checkbox", false, loader);
            this.cycleButton = Class.forName("net.minecraft.client.gui.components.CycleButton", false, loader);
            this.itemDisplay = Class.forName("net.minecraft.client.gui.components.ItemDisplayWidget", false, loader);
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
            case SLIDER -> {
                return slider(c, n);
            }
            case TOGGLE -> {
                Session s = c.session;
                String id = n.id();
                Object builder = Reflect.call(c.checkbox, "builder", c.literal(n.text()), c.font);
                builder = Reflect.call(builder, "selected", Boolean.parseBoolean(s.values.get(id)));
                builder = Reflect.call(builder, "onValueChange", proxy(c.loader,
                        "net.minecraft.client.gui.components.Checkbox$OnValueChange", args -> {
                            s.values.put(id, Boolean.toString((Boolean) args[1]));
                            fire(s, s.spec.changeHandler(id), "change " + id);
                        }));
                return Reflect.call(builder, "build");
            }
            case CYCLE -> {
                Session s = c.session;
                String id = n.id();
                java.util.function.Function<Object, Object> shown = o -> GameAccess.unchecked("cycle text", () -> c.literal((String) o));
                Object builder = Reflect.call(c.cycleButton, "builder", shown, s.values.get(id));
                builder = Reflect.call(builder, "withValues", n.options());
                return Reflect.call(builder, "create", 0, 0, n.width() > 0 ? n.width() : DEFAULT_BUTTON_WIDTH,
                        n.height() > 0 ? n.height() : FIELD_HEIGHT, c.literal(n.text()), proxy(c.loader,
                                "net.minecraft.client.gui.components.CycleButton$OnValueChange", args -> {
                                    s.values.put(id, (String) args[1]);
                                    fire(s, s.spec.changeHandler(id), "change " + id);
                                }));
            }
            case LIST -> {
                Session s = c.session;
                String id = n.id();
                Object column = Reflect.call(c.linear, "vertical");
                Reflect.call(column, "spacing", 2);
                Reflect.call(Reflect.call(column, "defaultCellSetting"), "alignHorizontallyCenter");
                if (n.keys().isEmpty()) {
                    Reflect.call(column, "addChild", Reflect.create(c.stringWidget, 0, 0,
                            (Integer) Reflect.call(c.font, "width", "(empty)"), c.lineHeight, c.literal("(empty)"), c.font));
                }
                String selected = s.values.get(id);
                for (int i = 0; i < n.keys().size(); i++) {
                    String key = n.keys().get(i);
                    boolean on = key.equals(selected);
                    String label = (on ? "\u00a7e> " : "  ") + n.options().get(i);
                    Object row = ClientScreens.button(c.screen, label, 0, 0, n.width() > 0 ? n.width() : DEFAULT_BUTTON_WIDTH,
                            n.height() > 0 ? n.height() : FIELD_HEIGHT, () -> {
                                if (!key.equals(s.values.get(id))) {
                                    s.changed(id, key);
                                }
                            });
                    Reflect.call(column, "addChild", row);
                }
                return column;
            }
            case TABS -> {
                Session s = c.session;
                String id = n.id();
                Object strip = Reflect.call(c.linear, "horizontal");
                Reflect.call(strip, "spacing", 2);
                String selected = s.values.get(id);
                int selectedAt = Math.max(0, n.keys().indexOf(selected));
                for (int i = 0; i < n.keys().size(); i++) {
                    String key = n.keys().get(i);
                    Object tab = ClientScreens.button(c.screen, n.options().get(i), 0, 0, n.width() > 0 ? n.width() : 70,
                            n.height() > 0 ? n.height() : FIELD_HEIGHT, () -> {
                                if (!key.equals(s.values.get(id))) {
                                    s.changed(id, key);
                                }
                            });
                    if (i == selectedAt) {
                        tab.getClass().getField("active").setBoolean(tab, false);
                    }
                    Reflect.call(strip, "addChild", tab);
                }
                Object column = Reflect.call(c.linear, "vertical");
                Reflect.call(column, "spacing", SPACING);
                Reflect.call(Reflect.call(column, "defaultCellSetting"), "alignHorizontallyCenter");
                Reflect.call(column, "addChild", strip);
                Reflect.call(column, "addChild", element(c, n.children().get(selectedAt)));
                return column;
            }
            case ITEM_ICON -> {
                Object stack = ItemAccess.vanillaStack(c.screen, n.text(), n.selected());
                return Reflect.create(c.itemDisplay, Facades.field(c.screen, "minecraft"), 0, 0, 16, 16, c.literal(n.text()), stack,
                        true, true);
            }
            default -> throw new IllegalStateException("unknown node kind " + n.kind());
        }
    }


    // ---- slider ----

    private volatile Class<?> sliderClass;

    /** The generated {@code ArborSlider}, defined next to {@code AbstractSliderButton} on first use. */
    private Class<?> sliderClass(Object gameObject) throws ReflectiveOperationException {
        Class<?> g = sliderClass;
        if (g == null) {
            synchronized (this) {
                if (sliderClass == null) {
                    Class<?> sup = Reflect.gameClass(gameObject, "net.minecraft.client.gui.components.AbstractSliderButton");
                    byte[] bytes = (byte[]) Class.forName("dev.danielstephenson.arbor.agent.SliderClassGenerator")
                            .getMethod("bytes").invoke(null);
                    sliderClass = MethodHandles.privateLookupIn(sup, MethodHandles.lookup()).defineClass(bytes);
                    ModLoader.log("defined ArborSlider (UI sliders)");
                }
                g = sliderClass;
            }
        }
        return g;
    }

    private Object slider(Ctx c, Node n) throws ReflectiveOperationException {
        Session s = c.session;
        String id = n.id();
        double current = Double.parseDouble(s.values.get(id));
        double normalized = (current - n.min()) / (n.max() - n.min());
        boolean[] armed = {false};
        Consumer<Object> message = w -> {
            if (armed[0]) {
                GameAccess.unchecked("slider label", () -> Reflect.call(w, "setMessage",
                        c.literal(n.text() + ": " + s.values.get(id))));
            }
        };
        Consumer<Object> apply = w -> {
            if (!armed[0]) {
                return;
            }
            GameAccess.unchecked("slider value", () -> {
                double v = (Double) Reflect.call(w, "arborValue");
                double actual = snap(n, n.min() + v * (n.max() - n.min()));
                double snapped = (actual - n.min()) / (n.max() - n.min());
                if (Math.abs(snapped - v) > 1e-9) {
                    Reflect.call(w, "arborRaw", snapped);
                }
                String text = formatNumber(actual);
                if (!text.equals(s.values.get(id))) {
                    s.values.put(id, text);
                    fire(s, s.spec.changeHandler(id), "change " + id);
                }
                return null;
            });
        };
        Object w = Reflect.create(sliderClass(c.screen), 0, 0, n.width() > 0 ? n.width() : DEFAULT_BUTTON_WIDTH,
                n.height() > 0 ? n.height() : FIELD_HEIGHT, c.literal(n.text() + ": " + s.values.get(id)), normalized, message, apply);
        armed[0] = true;
        return w;
    }

    /** {@code value} clamped to the slider's range and rounded to the nearest {@code min + n * step}. */
    static double snap(Node n, double value) {
        double clamped = Math.max(n.min(), Math.min(n.max(), value));
        double steps = Math.rint((clamped - n.min()) / n.step());
        double snapped = n.min() + steps * n.step();
        // the last step may not reach max exactly; stay inside the range and drop float noise
        snapped = Math.min(n.max(), snapped);
        return new java.math.BigDecimal(snapped).round(new java.math.MathContext(12)).doubleValue();
    }

    /** A slider value as text: {@code 7}, {@code 2.5} (no trailing {@code .0}). */
    static String formatNumber(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    /** A proxy of a game callback interface (a method whose args, receiver first, go to {@code handler}); a throw is logged. */
    private static Object proxy(ClassLoader loader, String type, Consumer<Object[]> handler) throws ClassNotFoundException {
        Class<?> iface = Class.forName(type, false, loader);
        InvocationHandler h = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return method.getName().equals("toString") ? "ArborUi(" + type + ")" : null;
            }
            try {
                handler.accept(args);
            } catch (Throwable t) {
                ModLoader.log("UI callback failed: " + t);
            }
            return null;
        };
        return Proxy.newProxyInstance(loader, new Class<?>[] {iface}, h);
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
