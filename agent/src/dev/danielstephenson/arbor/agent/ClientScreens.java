package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModScreen;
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
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Mod screens. The game's {@code Screen} is abstract with a protected constructor and an empty
 * protected {@code init()} (javap, 26.3), and {@code Screen.init(int, int)} (final) rebuilds the widgets
 * by calling {@code init()} on every open and resize; so a mod screen needs a subclass whose
 * {@code init()} calls back into the agent. {@link ScreenClassGenerator} writes it at runtime. The
 * widgets are plain game widgets added by reflection in {@link #init}: a {@code StringWidget} per
 * line of text and a {@code Button} (built with {@code Button.builder(Component, OnPress).bounds(...)})
 * per button, through the protected {@code Screen.addRenderableWidget}. The screen is shown with
 * {@code Gui.setScreen(Screen)} (null closes it), the call {@code Minecraft.setScreenAndShow} makes.
 */
final class ClientScreens {
    private static final String NAME = "net.minecraft.client.gui.screens.ArborModScreen";
    private static final String SCREEN = "net.minecraft.client.gui.screens.Screen";
    private static final int BUTTON_WIDTH = 200;
    private static final int BUTTON_HEIGHT = 20;

    private final Map<Object, ModScreen> open = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object, Function<Object, Client>> clientFor = Collections.synchronizedMap(new WeakHashMap<>());
    /** The screen that was showing when a mod screen opened, restored when it closes. */
    private final Map<Object, Object> previous = Collections.synchronizedMap(new WeakHashMap<>());
    /** The text in each screen's edit boxes (kept across the rebuild a window resize causes). */
    private final Map<Object, Map<String, String>> fieldValues = Collections.synchronizedMap(new WeakHashMap<>());
    private final UiScreens ui = new UiScreens(this);
    private volatile Class<?> generated;

    /** Shows {@code spec} to the player (client thread). */
    void open(Object minecraft, ModScreen spec, Function<Object, Client> clients) {
        GameAccess.unchecked("open mod screen", () -> {
            Class<?> type = screenClass(minecraft);
            Object screen = Reflect.create(type, GameAccess.text(minecraft, spec.title()));
            Object before = Reflect.call(Facades.field(minecraft, "gui"), "screen");
            if (before != null) {
                previous.put(screen, before);
            }
            open.put(screen, spec);
            clientFor.put(screen, clients);
            Reflect.call(Facades.field(minecraft, "gui"), "setScreen", screen);
            return null;
        });
    }

    UiScreens ui() {
        return ui;
    }

    /**
     * Whether a server screen may open now: no screen is showing, the one showing is the server's own, or it is
     * the chat box (a clicked "[Open ...]" link or a typed command runs while chat is still up). The chat box is
     * closed first, so closing the server screen returns to the game, not to a stale chat box.
     */
    boolean freeForServerScreen(Object minecraft, dev.danielstephenson.arbor.api.UiHandle own) {
        return GameAccess.unchecked("current screen", () -> {
            Object gui = Facades.field(minecraft, "gui");
            Object current = Reflect.call(gui, "screen");
            if (current != null && current.getClass().getName().equals(CHAT)) {
                Reflect.call(gui, "setScreen", (Object) null);
                return true;
            }
            return current == null || (own != null && ui.presence(own) == UiScreens.Presence.SHOWING);
        });
    }

    /** The plain chat box only: not InBedChatScreen, whose closing would wake a sleeping player. */
    private static final String CHAT = "net.minecraft.client.gui.screens.ChatScreen";

    /** Closes {@code handle}'s screen, and only that one: false when it is not the screen showing now. */
    boolean closeUi(Object minecraft, dev.danielstephenson.arbor.api.UiHandle handle) {
        return GameAccess.unchecked("close UI screen", () -> {
            if (ui.presence(handle) != UiScreens.Presence.SHOWING) {
                return false;
            }
            Object gui = Facades.field(minecraft, "gui");
            Reflect.call(gui, "setScreen", previous.get(Reflect.call(gui, "screen")));
            return true;
        });
    }

    /** Closes the current screen if it is one of ours. */
    void close(Object minecraft) {
        GameAccess.unchecked("close mod screen", () -> {
            Object gui = Facades.field(minecraft, "gui");
            Object current = Reflect.call(gui, "screen");
            if (current != null && (open.containsKey(current) || ui.owns(current))) {
                Reflect.call(gui, "setScreen", previous.get(current));
            }
            return null;
        });
    }

    /** Hook {@code screen_removed}: a mod screen closed; UI screens give back their image textures. */
    void removed(Object screen) {
        ui.removed(screen);
    }

    /** Hook {@code screen_draw}: paints the canvases of a UI screen. */
    void draw(Object screen, Object extractor) {
        ui.draw(screen, extractor);
    }

    /** The whole-screen canvas for {@code onScreenDraw} listeners, or null when {@code screen} is not a UI screen. */
    dev.danielstephenson.arbor.api.UiCanvas screenCanvas(Object screen, Object extractor) {
        return ui.screenCanvas(screen, extractor);
    }

    /** Hook {@code screen_init}: fills a mod screen with its widgets. */
    void init(Object screen) {
        if (ui.init(screen)) {
            return;
        }
        ModScreen spec = open.get(screen);
        if (spec == null) {
            return;
        }
        try {
            build(screen, spec);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not build mod screen " + spec.title() + ": " + e);
        }
    }

    private void build(Object screen, ModScreen spec) throws ReflectiveOperationException {
        Object font = Facades.field(screen, "font");
        int width = (Integer) Facades.field(screen, "width");
        int height = (Integer) Facades.field(screen, "height");
        int lineHeight = (Integer) Facades.field(font, "lineHeight");
        ClassLoader loader = screen.getClass().getClassLoader();
        Class<?> component = Class.forName("net.minecraft.network.chat.Component", false, loader);
        Class<?> stringWidget = Class.forName("net.minecraft.client.gui.components.StringWidget", false, loader);
        Method add = addRenderableWidget(screen.getClass());
        Map<String, String> values = fieldValues.computeIfAbsent(screen, k -> initialValues(spec));
        Function<Object, Client> clients = clientFor.get(screen);

        // the rows in order, then the footer buttons: the whole screen when it fits (centered, as before)
        List<ModScreen.Row> rows = new ArrayList<>(spec.rows());
        spec.footerButtons().forEach(f -> rows.add(new ModScreen.ButtonRow(f)));
        int total = lineHeight + 14 + rowsHeight(rows, lineHeight) + (rows.stream().anyMatch(r -> r instanceof ModScreen.ButtonRow) ? 10 : 0);
        add.invoke(screen, text(stringWidget, component, font, spec.title(), width, Math.max(8, (height - total) / 2), lineHeight));
        if (total <= height - 16) {
            int y = Math.max(8, (height - total) / 2) + lineHeight + 14;
            boolean gap = false;
            for (ModScreen.Row r : rows) {
                if (r instanceof ModScreen.ButtonRow && !gap) {
                    y += 10;
                    gap = true;
                }
                y += place(screen, add, r, stringWidget, component, font, width, y, lineHeight, values, clients);
            }
            return;
        }
        buildScrolling(screen, spec, add, stringWidget, component, font, width, height, lineHeight, values, clients);
    }

    /**
     * A column taller than the window: the rows go in a {@code LinearLayout.vertical()} inside a
     * {@code ScrollableLayout(Minecraft, Layout, maxHeight)} (javap, 26.3), which scrolls with the mouse wheel and draws a
     * scroll bar; footer buttons are stacked under it, where they stay in view.
     */
    private void buildScrolling(Object screen, ModScreen spec, Method add, Class<?> stringWidget, Class<?> component,
                                Object font, int width, int height, int lineHeight, Map<String, String> values,
                                Function<Object, Client> clients) throws ReflectiveOperationException {
        ClassLoader loader = screen.getClass().getClassLoader();
        Class<?> linearType = Class.forName("net.minecraft.client.gui.layouts.LinearLayout", false, loader);
        Class<?> scrollType = Class.forName("net.minecraft.client.gui.components.ScrollableLayout", false, loader);
        Class<?> layoutType = Class.forName("net.minecraft.client.gui.layouts.Layout", false, loader);
        int top = 8 + lineHeight + 8;
        int footerHeight = spec.footerButtons().size() * (BUTTON_HEIGHT + 4);
        int bottom = height - 8 - footerHeight;
        Object linear = Reflect.call(linearType, "vertical");
        Reflect.call(linear, "spacing", 3);
        Reflect.call(Reflect.call(linear, "defaultCellSetting"), "alignHorizontallyCenter");
        List<Object> widgets = new ArrayList<>();
        for (ModScreen.Row r : spec.rows()) {
            for (Object w : widgetsOf(screen, r, stringWidget, component, font, values, clients)) {
                Reflect.call(linear, "addChild", w);
            }
        }
        Object scroll = Reflect.create(scrollType, Facades.field(screen, "minecraft"), layoutType.cast(linear), Math.max(40, bottom - top));
        Reflect.call(scroll, "arrangeElements");
        Reflect.call(scroll, "setX", (width - (Integer) Reflect.call(scroll, "getWidth")) / 2);
        Reflect.call(scroll, "setY", top);
        Reflect.call(scroll, "visitWidgets", (Consumer<Object>) w -> {
            try {
                add.invoke(screen, w);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        int y = bottom + 4;
        for (ModScreen.Button b : spec.footerButtons()) {
            add.invoke(screen, button(screen, b.label(), (width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT,
                    () -> b.action().accept(clients == null ? null : clients.apply(screen), new LinkedHashMap<>(values))));
            y += BUTTON_HEIGHT + 4;
        }
        ModLoader.log("mod screen " + spec.title() + " scrolls: " + spec.rows().size() + " rows in " + (bottom - top) + " px");
    }

    private static Map<String, String> initialValues(ModScreen spec) {
        Map<String, String> values = new LinkedHashMap<>();
        spec.fields().forEach(f -> values.put(f.id(), f.initial()));
        return values;
    }

    private static int rowsHeight(List<ModScreen.Row> rows, int lineHeight) {
        int h = 0;
        for (ModScreen.Row r : rows) {
            h += rowHeight(r, lineHeight);
        }
        return h;
    }

    private static int rowHeight(ModScreen.Row r, int lineHeight) {
        if (r instanceof ModScreen.FieldRow) {
            return lineHeight + 3 + BUTTON_HEIGHT + 4;
        }
        return r instanceof ModScreen.ButtonRow ? BUTTON_HEIGHT + 4 : lineHeight + 3;
    }

    /** Adds one row at {@code y}, each widget centered (absolute layout); returns its height. */
    private int place(Object screen, Method add, ModScreen.Row r, Class<?> stringWidget, Class<?> component, Object font,
                      int width, int y, int lineHeight, Map<String, String> values, Function<Object, Client> clients)
            throws ReflectiveOperationException {
        int at = y;
        for (Object w : widgetsOf(screen, r, stringWidget, component, font, values, clients)) {
            Reflect.call(w, "setX", (width - (Integer) Reflect.call(w, "getWidth")) / 2);
            Reflect.call(w, "setY", at);
            add.invoke(screen, w);
            at += (Integer) Reflect.call(w, "getHeight") + (stringWidget.isInstance(w) ? 3 : 4);
        }
        return rowHeight(r, lineHeight);
    }

    /** The game widgets of a row: a StringWidget, a label and an EditBox, or a Button. */
    private List<Object> widgetsOf(Object screen, ModScreen.Row r, Class<?> stringWidget, Class<?> component, Object font,
                                   Map<String, String> values, Function<Object, Client> clients)
            throws ReflectiveOperationException {
        int lineHeight = (Integer) Facades.field(font, "lineHeight");
        if (r instanceof ModScreen.Text t) {
            return List.of(text(stringWidget, component, font, t.text(), 0, 0, lineHeight));
        }
        if (r instanceof ModScreen.FieldRow f) {
            Class<?> editBox = Class.forName("net.minecraft.client.gui.components.EditBox", false, screen.getClass().getClassLoader());
            Object label = text(stringWidget, component, font, f.field().label(), 0, 0, lineHeight);
            Object box = Reflect.create(editBox, font, 0, 0, BUTTON_WIDTH, BUTTON_HEIGHT, Reflect.call(component, "literal", f.field().label()));
            Reflect.call(box, "setMaxLength", 256);
            Reflect.call(box, "setValue", values.getOrDefault(f.field().id(), f.field().initial()));
            Reflect.call(box, "setResponder", (Consumer<String>) v -> values.put(f.field().id(), v));
            return List.of(label, box);
        }
        ModScreen.Button b = ((ModScreen.ButtonRow) r).button();
        return List.of(button(screen, b.label(), 0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                () -> b.action().accept(clients == null ? null : clients.apply(screen), new LinkedHashMap<>(values))));
    }

    /**
     * Adds a plain game button to any screen ({@code screen} is a game {@code Screen} whose widgets were just
     * built): {@code Button.builder(Component, OnPress).bounds(x, y, w, h).build()} through
     * {@code Screen.addRenderableWidget}. {@code onClick} runs on the client thread.
     */
    void addButton(Object screen, String label, int x, int y, int w, int h, Runnable onClick)
            throws ReflectiveOperationException {
        addRenderableWidget(screen.getClass()).invoke(screen, button(screen, label, x, y, w, h, onClick));
    }

    static Object button(Object screen, String label, int x, int y, int w, int h, Runnable onClick)
            throws ReflectiveOperationException {
        ClassLoader loader = screen.getClass().getClassLoader();
        Class<?> component = Class.forName("net.minecraft.network.chat.Component", false, loader);
        Class<?> button = Class.forName("net.minecraft.client.gui.components.Button", false, loader);
        Class<?> onPress = Class.forName("net.minecraft.client.gui.components.Button$OnPress", false, loader);
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return method.getName().equals("toString") ? "ArborButton(" + label + ")" : null;
            }
            try {
                onClick.run();
            } catch (Throwable t) {
                System.err.println("[arbor] button " + label + " failed: " + t);
            }
            return null;
        };
        Object press = Proxy.newProxyInstance(loader, new Class<?>[] {onPress}, handler);
        Object builder = Reflect.call(button, "builder", Reflect.call(component, "literal", label), press);
        builder = Reflect.call(builder, "bounds", x, y, w, h);
        return Reflect.call(builder, "build");
    }

    /** A centered line of text: {@code new StringWidget(x, y, w, h, Component, Font)}. */
    private static Object text(Class<?> stringWidget, Class<?> component, Object font, String text,
                               int screenWidth, int y, int lineHeight) throws ReflectiveOperationException {
        int w = (Integer) Reflect.call(font, "width", text);
        return Reflect.create(stringWidget, (screenWidth - w) / 2, y, Math.max(1, w), lineHeight,
                Reflect.call(component, "literal", text), font);
    }

    /** The protected generic {@code Screen.addRenderableWidget(T)}. */
    private static Method addRenderableWidget(Class<?> screenClass) throws NoSuchMethodException {
        return protectedMethod(screenClass, "addRenderableWidget", 1);
    }

    /** A (possibly protected) method of a screen class or its superclasses, made accessible. */
    static Method protectedMethod(Class<?> screenClass, String name, int parameters) throws NoSuchMethodException {
        for (Class<?> c = screenClass; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == parameters) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new NoSuchMethodException("Screen." + name);
    }

    /** A new, unopened mod screen with this title (the generated subclass). */
    Object newScreen(Object minecraft, String title) throws ReflectiveOperationException {
        return Reflect.create(screenClass(minecraft), GameAccess.text(minecraft, title));
    }

    /** Shows {@code screen}, remembering the screen that was showing so closing returns to it. */
    void show(Object minecraft, Object screen) throws ReflectiveOperationException {
        Object before = Reflect.call(Facades.field(minecraft, "gui"), "screen");
        if (before != null) {
            previous.put(screen, before);
        }
        Reflect.call(Facades.field(minecraft, "gui"), "setScreen", screen);
    }

    /** Defines the generated subclass next to {@code Screen}, once. */
    private Class<?> screenClass(Object gameObject) throws ReflectiveOperationException {
        Class<?> g = generated;
        if (g != null) {
            return g;
        }
        synchronized (this) {
            if (generated == null) {
                Class<?> screen = Reflect.gameClass(gameObject, SCREEN);
                byte[] bytes = (byte[]) Class.forName("dev.danielstephenson.arbor.agent.ScreenClassGenerator")
                        .getMethod("bytes").invoke(null);
                generated = MethodHandles.privateLookupIn(screen, MethodHandles.lookup()).defineClass(bytes);
                ModLoader.log("defined " + NAME + " (mod screens)");
            }
            return generated;
        }
    }
}
