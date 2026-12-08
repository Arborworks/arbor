package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModScreen;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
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

    /** Closes the current screen if it is one of ours. */
    void close(Object minecraft) {
        GameAccess.unchecked("close mod screen", () -> {
            Object gui = Facades.field(minecraft, "gui");
            Object current = Reflect.call(gui, "screen");
            if (current != null && open.containsKey(current)) {
                Reflect.call(gui, "setScreen", previous.get(current));
            }
            return null;
        });
    }

    /** Hook {@code screen_init}: fills a mod screen with its widgets. */
    void init(Object screen) {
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

        int total = lineHeight + 14 + (spec.lines().size()) * (lineHeight + 3)
                + (spec.buttons().isEmpty() ? 0 : 10 + spec.buttons().size() * (BUTTON_HEIGHT + 4));
        int y = Math.max(8, (height - total) / 2);
        add.invoke(screen, text(stringWidget, component, font, spec.title(), width, y, lineHeight));
        y += lineHeight + 14;
        for (String line : spec.lines()) {
            add.invoke(screen, text(stringWidget, component, font, line, width, y, lineHeight));
            y += lineHeight + 3;
        }
        if (!spec.buttons().isEmpty()) {
            y += 10;
        }
        Function<Object, Client> clients = clientFor.get(screen);
        for (ModScreen.Button b : spec.buttons()) {
            add.invoke(screen, button(screen, b.label(), (width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT,
                    () -> b.onClick().accept(clients == null ? null : clients.apply(screen))));
            y += BUTTON_HEIGHT + 4;
        }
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

    private static Object button(Object screen, String label, int x, int y, int w, int h, Runnable onClick)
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
        for (Class<?> c = screenClass; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals("addRenderableWidget") && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new NoSuchMethodException("Screen.addRenderableWidget");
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
