package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.UiCanvas;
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
import java.util.Objects;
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
    /** Room kept free at each side of the screen when fitting rows and wrapping labels. */
    private static final int EDGE = 10;
    /** Narrowest a default-width button or field gets when a row is shrunk to fit the screen. */
    private static final int MIN_FIT_WIDTH = 40;
    private static final int FIELD_HEIGHT = 20;

    private final ClientScreens base;
    private final Map<Object, Session> sessions = Collections.synchronizedMap(new WeakHashMap<>());
    private final UiImages images = new UiImages();

    UiScreens(ClientScreens base) {
        this.base = base;
    }

    /** One open (or about to open) UI screen. */
    private final class Session implements UiHandle, UiState {
        volatile UiScreen spec;
        volatile boolean shown;
        final Function<Object, Client> clients;
        final Consumer<Runnable> onClientThread;
        final Object minecraft;
        volatile Node root;
        private volatile java.lang.ref.WeakReference<Object> screenRef = new java.lang.ref.WeakReference<>(null);
        /** The value of every stateful widget; a change re-evaluates the {@code enabledIf}/{@code visibleIf} conditions. */
        final Map<String, String> values = new LinkedHashMap<>() {
            @Override public String put(String key, String value) {
                String before = super.put(key, value);
                if (!Objects.equals(before, value)) {
                    onClientThread.accept(Session.this::applyConditions);   // widgets are only touched on the client thread
                }
                return before;
            }
        };
        /** Texture keys of the images this screen holds ({@link UiImages}); released when it closes. */
        volatile java.util.Set<String> held = new java.util.LinkedHashSet<>();
        /** Per widget of the current build: the conditions (all of them) that must hold for it to be enabled / visible. */
        final Map<Object, List<String>> enabledConds = new java.util.IdentityHashMap<>();
        final Map<Object, List<String>> visibleConds = new java.util.IdentityHashMap<>();
        /** The image widgets of the current build with their nodes. */
        final List<Object[]> imageWidgets = new ArrayList<>();
        final Map<String, Object> boxes = new LinkedHashMap<>();
        /** Every id-carrying node of the current tree, by id (tab content included). */
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final List<CanvasSlot> canvases = new ArrayList<>();
        final CanvasBudget budget;
        final java.util.Set<String> reported = GameCanvas.newReported();
        boolean quiet;

        Session(UiScreen spec, Object minecraft, Function<Object, Client> clients, Consumer<Runnable> onClientThread) {
            this.spec = spec;
            this.root = spec.root();
            this.minecraft = minecraft;
            this.clients = clients;
            this.onClientThread = onClientThread;
            this.budget = new CanvasBudget(UiCanvas.MAX_PRIMITIVES, "UI screen " + spec.title(), ModLoader::log);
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

        boolean holds(String condition) {
            boolean negate = condition.startsWith("!");
            String v = values.get(negate ? condition.substring(1) : condition);
            boolean truthy = v != null && !v.isEmpty() && !v.equals("false") && !v.equals("0");
            return truthy != negate;
        }

        /** Sets {@code active}/{@code visible} of the widgets that carry conditions (no rebuild, so focus and typed text stay). */
        void applyConditions() {
            synchronized (enabledConds) {
                enabledConds.forEach((w, conds) -> setFlag(w, "active", conds.stream().allMatch(this::holds)));
                visibleConds.forEach((w, conds) -> setFlag(w, "visible", conds.stream().allMatch(this::holds)));
            }
        }

        private void setFlag(Object widget, String field, boolean value) {
            try {
                widget.getClass().getField(field).setBoolean(widget, value);
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("UI condition could not set " + field + ": " + e);
            }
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
                values.keySet().retainAll(UiScreen.validate(newRoot).keySet()); // fields that left the tree are gone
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
            session.shown = true;
            return null;
        }));
        return session;
    }

    /** Where a screen stands: not shown yet, on the player's screen, or gone (Escape, another screen took over, closed). */
    enum Presence { NOT_YET, SHOWING, GONE }

    Presence presence(UiHandle handle) {
        if (!(handle instanceof Session s)) {
            return Presence.GONE;
        }
        if (!s.shown) {
            return Presence.NOT_YET;
        }
        Object screen = s.screen();
        return screen != null && s.isCurrent(screen) ? Presence.SHOWING : Presence.GONE;
    }

    /** Server screens: swaps the tree and the handlers of a showing screen (client thread). */
    void respec(UiHandle handle, UiScreen spec) {
        if (handle instanceof Session s) {
            s.spec = spec;
            s.replaceRoot(spec.root());
        }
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

    /**
     * Builds the widgets. The textures of this build are held in a fresh set; once it is done, those of the previous
     * build that are no longer used are released (a texture used by both stays registered), and a failed build gives
     * back everything it took, so rebuilds never add up toward the image limits.
     */
    private void build(Object screen, Session s) throws ReflectiveOperationException {
        java.util.Set<String> previous = s.held;
        java.util.Set<String> next = new java.util.LinkedHashSet<>();
        s.held = next;
        try {
            buildWidgets(screen, s);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            images.release(screen, next);
            throw e;
        } finally {
            images.release(screen, previous);
        }
    }

    private void buildWidgets(Object screen, Session s) throws ReflectiveOperationException {
        Ctx c = new Ctx(screen, s);
        s.boxes.clear();
        synchronized (s.enabledConds) {
            s.enabledConds.clear();
            s.visibleConds.clear();
        }
        s.imageWidgets.clear();
        s.canvases.clear();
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
        s.applyConditions();
        logImages(screen, s);
    }

    /** One line per image after layout: its place in GUI pixels and the GUI scale, so a test can find it in a screenshot. */
    private void logImages(Object screen, Session s) throws ReflectiveOperationException {
        if (s.imageWidgets.isEmpty()) {
            return;
        }
        Object window = Reflect.call(Facades.field(screen, "minecraft"), "getWindow");
        Object scale = Reflect.call(window, "getGuiScale");
        for (Object[] image : s.imageWidgets) {
            Object w = image[0];
            ModLoader.log("UI image drawn: " + ((Node) image[1]).text() + " gui=" + Reflect.call(w, "getX") + "," + Reflect.call(w, "getY")
                    + "," + Reflect.call(w, "getWidth") + "x" + Reflect.call(w, "getHeight") + " scale=" + scale
                    + " window=" + Reflect.call(window, "getWidth") + "x" + Reflect.call(window, "getHeight")
                    + " live-textures=" + images.live());
        }
    }

    /** Hook {@code screen_removed}: the screen closed or was replaced; its image textures go back. */
    void removed(Object screen) {
        Session s = sessions.get(screen);
        if (s == null || s.held.isEmpty()) {
            return;
        }
        int held = s.held.size();
        int released = images.release(screen, s.held);
        ModLoader.log("UI images: screen " + s.spec.title() + " closed, held " + held + " textures, released " + released
                + ", " + images.live() + " still live");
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
        final Class<?> multiLineText;
        /** Width of buttons and fields that set none: {@link #DEFAULT_BUTTON_WIDTH}, less inside a row that would overflow. */
        int defaultWidth = DEFAULT_BUTTON_WIDTH;
        final Class<?> editBox;
        final Class<?> linear;
        final Class<?> grid;
        final Class<?> frame;
        final Class<?> spacer;
        final Class<?> checkbox;
        final Class<?> cycleButton;
        final Class<?> itemDisplay;
        final ClassLoader loader;
        /** Conditions of the containers being built (see {@link #element}), and the widgets that already have a tooltip. */
        final List<String> enabled = new ArrayList<>();
        final List<String> visible = new ArrayList<>();
        final java.util.Set<Object> tipped = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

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
            this.multiLineText = Class.forName("net.minecraft.client.gui.components.MultiLineTextWidget", false, loader);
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

    /** One tree node as a game LayoutElement, with its tooltip and conditions (its own and its containers') applied to its widgets. */
    private Object element(Ctx c, Node n) throws ReflectiveOperationException {
        int enabledDepth = c.enabled.size();
        int visibleDepth = c.visible.size();
        if (!n.enabledIf().isEmpty()) {
            c.enabled.add(n.enabledIf());
        }
        if (!n.visibleIf().isEmpty()) {
            c.visible.add(n.visibleIf());
        }
        try {
            Object built = plainElement(c, n);
            if (!n.tooltip().isEmpty() || !c.enabled.isEmpty() || !c.visible.isEmpty()) {
                decorate(c, n, built);
            }
            return built;
        } finally {
            c.enabled.subList(enabledDepth, c.enabled.size()).clear();
            c.visible.subList(visibleDepth, c.visible.size()).clear();
        }
    }

    /**
     * Gives the widgets under {@code built} their tooltip and conditions. The innermost node decorates first, so a
     * widget keeps its own tooltip and the full list of conditions of all its containers.
     */
    private void decorate(Ctx c, Node n, Object built) throws ReflectiveOperationException {
        Session s = c.session;
        List<String> enabled = List.copyOf(c.enabled);
        List<String> visible = List.copyOf(c.visible);
        Object tooltip = n.tooltip().isEmpty() ? null
                : Reflect.call(Class.forName("net.minecraft.client.gui.components.Tooltip", false, c.loader), "create", c.literal(n.tooltip()));
        Reflect.call(built, "visitWidgets", (Consumer<Object>) w -> GameAccess.unchecked("tooltip and conditions", () -> {
            if (tooltip != null && c.tipped.add(w)) {
                Reflect.call(w, "setTooltip", tooltip);
            }
            synchronized (s.enabledConds) {
                if (!enabled.isEmpty()) {
                    s.enabledConds.putIfAbsent(w, enabled);
                }
                if (!visible.isEmpty()) {
                    s.visibleConds.putIfAbsent(w, visible);
                }
            }
            return null;
        }));
    }

    /**
     * The width for this row's buttons and fields that set none: the usual {@link #DEFAULT_BUTTON_WIDTH}, or less
     * when that many of them would run past the screen's edges (four 150 px buttons do on a 512 px wide GUI).
     */
    private static int fitWidth(Ctx c, Node row) throws ReflectiveOperationException {
        int fixed = SPACING * Math.max(0, row.children().size() - 1);
        int flexible = 0;
        for (Node child : row.children()) {
            boolean sized = child.kind() == Node.Kind.BUTTON || child.kind() == Node.Kind.TEXT_FIELD;
            if (sized && child.width() <= 0) {
                flexible++;
            } else if (sized || child.kind() == Node.Kind.SPACER) {
                fixed += child.width();
            } else if (child.kind() == Node.Kind.LABEL) {
                fixed += (Integer) Reflect.call(c.font, "width", child.text());
            } else {
                return c.defaultWidth; // nested containers and other widgets: leave the row as it is
            }
        }
        int available = c.screenWidth - 2 * EDGE - fixed;
        if (flexible == 0 || flexible * c.defaultWidth <= available) {
            return c.defaultWidth;
        }
        return Math.max(MIN_FIT_WIDTH, available / flexible);
    }

    private Object plainElement(Ctx c, Node n) throws ReflectiveOperationException {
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
                int outer = c.defaultWidth;
                if (n.kind() == Node.Kind.ROW) {
                    c.defaultWidth = fitWidth(c, n);
                }
                try {
                    for (Node child : n.children()) {
                        Reflect.call(layout, "addChild", element(c, child));
                    }
                } finally {
                    c.defaultWidth = outer;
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
                int max = Math.max(MIN_FIT_WIDTH, c.screenWidth - 2 * EDGE);
                if (w > max) { // a long status line wraps instead of running off both edges
                    Object text = Reflect.create(c.multiLineText, c.literal(n.text()), c.font);
                    Reflect.call(text, "setMaxWidth", max);
                    Reflect.call(text, "setCentered", true);
                    return text;
                }
                return Reflect.create(c.stringWidget, 0, 0, w, c.lineHeight, c.literal(n.text()), c.font);
            }
            case BUTTON -> {
                Session s = c.session;
                String id = n.id();
                return ClientScreens.button(c.screen, n.text(), 0, 0, n.width() > 0 ? n.width() : c.defaultWidth,
                        n.height() > 0 ? n.height() : FIELD_HEIGHT, () -> fire(s, s.spec.clickHandler(id), "click " + id));
            }
            case TEXT_FIELD -> {
                Session s = c.session;
                String id = n.id();
                Object box = Reflect.create(c.editBox, c.font, 0, 0, n.width() > 0 ? n.width() : c.defaultWidth,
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
            case IMAGE -> {
                String texture = n.selected() == 1 ? images.acquire(c.screen, c.session.held, n.text(), n.data(), n.width(), n.height()) : n.text();
                Object id = Reflect.call(Reflect.gameClass(c.screen, "net.minecraft.resources.Identifier"), "parse", texture);
                Object widget = Reflect.call(Reflect.gameClass(c.screen, "net.minecraft.client.gui.components.ImageWidget"), "texture",
                        n.width(), n.height(), id, n.width(), n.height());
                c.session.imageWidgets.add(new Object[] {widget, n});
                return widget;
            }
            case ITEM_ICON -> {
                Object stack = ItemAccess.vanillaStack(c.screen, n.text(), n.selected());
                return Reflect.create(c.itemDisplay, Facades.field(c.screen, "minecraft"), 0, 0, 16, 16, c.literal(n.text()), stack,
                        true, true);
            }
            case CANVAS -> {
                // an empty spacer reserves the layout space; draw() paints the painter there, after the widgets
                Object spacer = Reflect.create(c.spacer, n.width(), n.height());
                c.session.canvases.add(new CanvasSlot(spacer, n.width(), n.height(), n.painter()));
                return spacer;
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

    /** A canvas node's reserved layout element, size and painter. */
    private record CanvasSlot(Object element, int width, int height, java.util.function.Consumer<UiCanvas> painter) {}

    /** Hook {@code screen_draw}: paints the canvases of a UI screen (after its widgets). */
    void draw(Object screen, Object extractor) {
        LiveImages.flush();
        Session s = sessions.get(screen);
        if (s == null || s.canvases.isEmpty()) {
            return;
        }
        s.budget.newFrame();
        Object font = Facades.field(screen, "font");
        int w = (Integer) Facades.field(screen, "width");
        int h = (Integer) Facades.field(screen, "height");
        for (CanvasSlot slot : s.canvases) {
            try {
                int x = (Integer) Reflect.call(slot.element(), "getX");
                int y = (Integer) Reflect.call(slot.element(), "getY");
                GameCanvas canvas = new GameCanvas(extractor, font, slot.width(), slot.height(), s.budget, s.reported);
                if (s.reported.add("canvas rect " + x + "," + y + "," + slot.width() + "," + slot.height())) {
                    ModLoader.log("canvas: drawing " + slot.width() + "x" + slot.height() + " at " + x + "," + y
                            + " on a " + w + "x" + h + " screen");
                }
                canvas.clippedAt(x, y, () -> slot.painter().accept(canvas));
            } catch (ReflectiveOperationException | RuntimeException e) {
                if (s.reported.add("painter " + e)) {
                    ModLoader.log("canvas painter of UI screen " + s.spec.title() + " failed: " + e);
                }
            }
        }
    }

    /** A canvas over the whole screen for {@code onScreenDraw} listeners (sharing the frame's budget), or null for a screen that is not ours. */
    UiCanvas screenCanvas(Object screen, Object extractor) {
        Session s = sessions.get(screen);
        if (s == null) {
            return null;
        }
        return new GameCanvas(extractor, Facades.field(screen, "font"), (Integer) Facades.field(screen, "width"),
                (Integer) Facades.field(screen, "height"), s.budget, s.reported);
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
