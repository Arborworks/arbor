package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModScreen;
import dev.danielstephenson.arbor.api.UiHandle;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.function.LongSupplier;

/**
 * The client side of the game as the API sees it: the {@code Minecraft} object the hooks hand us
 * (client_started, client_tick and client_stopping all pass {@code this}), chat output, the action
 * bar and mod screens. Game names (javap, 26.3): {@code Minecraft.gui} (public final {@code Gui}),
 * {@code Gui.hud} (public final {@code Hud}), {@code Hud.getChat()},
 * {@code ChatComponent.addClientSystemMessage(Component)}, {@code Hud.setOverlayMessage(Component, boolean)},
 * {@code BlockableEventLoop.execute(Runnable)} (inherited by {@code Minecraft}).
 */
final class ClientAccess {
    private volatile Object minecraft;
    private volatile Thread clientThread;
    private final LongSupplier ticks;
    private final ClientScreens screens;
    private volatile java.util.function.Supplier<ModScreen> modsScreen;
    private volatile java.util.function.Function<String, java.util.Optional<String>> policies = k -> java.util.Optional.empty();

    ClientAccess(LongSupplier ticks, ClientScreens screens) {
        this.ticks = ticks;
        this.screens = screens;
    }

    /** Remembers the game object of a client event ({@code tick} also records the client thread). */
    void capture(Object game, boolean tick) {
        minecraft = game;
        if (tick) {
            clientThread = Thread.currentThread();
        }
    }

    /** The Mods screen builder (set once by the event bus). */
    void modsScreen(java.util.function.Supplier<ModScreen> modsScreen) {
        this.modsScreen = modsScreen;
    }

    /** Where the server's feature policies come from (set once by the event bus). */
    void policies(java.util.function.Function<String, java.util.Optional<String>> policies) {
        this.policies = policies;
    }

    ClientScreens screens() {
        return screens;
    }

    Object minecraft() {
        return minecraft;
    }

    /** The facade mods see; {@code handle} is whatever object the event passed. */
    Client client(Object handle) {
        long count = ticks.getAsLong();
        return new Client() {
            @Override public long tickCount() { return count; }
            @Override public Object handle() { return handle; }
            @Override public void showMessage(String text) { onClientThread(() -> chat(text)); }
            @Override public void showActionBar(String text) { onClientThread(() -> actionBar(text)); }
            @Override public void openScreen(ModScreen screen) {
                if (screen == null) {
                    throw new IllegalArgumentException("screen is null");
                }
                onClientThread(() -> screens.open(minecraft(), screen, ClientAccess.this::client));
            }
            @Override public UiHandle openScreen(UiScreen screen) {
                if (screen == null) {
                    throw new IllegalArgumentException("screen is null");
                }
                return screens.ui().open(minecraft(), screen, ClientAccess.this::client, ClientAccess.this::onClientThread);
            }
            @Override public java.util.Optional<dev.danielstephenson.arbor.api.ClientWorld> world() {
                return java.util.Optional.ofNullable(ClientWorldView.of(minecraft()));
            }
            @Override public java.util.Optional<String> serverPolicy(String key) {
                FeaturePolicies.checkKey(key);
                return policies.apply(key);
            }
            @Override public dev.danielstephenson.arbor.api.LiveImage liveImage(String name, int width, int height) {
                LiveImages.minecraft(minecraft());
                return LiveImages.create(name, width, height);
            }
            @Override public boolean isKeyDown(int glfwKey) {
                return GameAccess.unchecked("InputConstants.isKeyDown", () -> {
                    Class<?> input = Reflect.gameClass(minecraft(), "com.mojang.blaze3d.platform.InputConstants");
                    return (Boolean) Reflect.call(input, "isKeyDown", glfwKey);
                });
            }
            @Override public boolean isMouseDown(int button) {
                return GameAccess.unchecked("MouseHandler.isXPressed", () -> {
                    String name = switch (button) {
                        case 0 -> "isLeftPressed";
                        case 1 -> "isRightPressed";
                        case 2 -> "isMiddlePressed";
                        default -> null;
                    };
                    return name != null && (Boolean) Reflect.call(Facades.field(minecraft(), "mouseHandler"), name);
                });
            }
            @Override public void openModsScreen() { openScreen(modsScreen.get()); }
            @Override public void closeScreen() { onClientThread(() -> screens.close(minecraft())); }
        };
    }

    private void chat(String text) {
        Object mc = requireMinecraft();
        Object hud = Facades.field(Facades.field(mc, "gui"), "hud");
        GameAccess.unchecked("ChatComponent.addClientSystemMessage", () ->
                Reflect.call(Reflect.call(hud, "getChat"), "addClientSystemMessage", GameAccess.text(mc, text)));
    }

    private void actionBar(String text) {
        Object mc = requireMinecraft();
        Object hud = Facades.field(Facades.field(mc, "gui"), "hud");
        GameAccess.unchecked("Hud.setOverlayMessage", () ->
                Reflect.call(hud, "setOverlayMessage", GameAccess.text(mc, text), false));
    }

    /** A toast in the top-right corner, the kind the game shows for its own notices ({@code SystemToast.add}). */
    void toast(String title, String body) {
        onClientThread(() -> {
            Object mc = requireMinecraft();
            GameAccess.unchecked("SystemToast.add", () -> {
                Class<?> id = Reflect.gameClass(mc, "net.minecraft.client.gui.components.toasts.SystemToast$SystemToastId");
                Class<?> toast = Reflect.gameClass(mc, "net.minecraft.client.gui.components.toasts.SystemToast");
                Class<?> component = Reflect.gameClass(mc, "net.minecraft.network.chat.Component");
                Class<?> manager = Reflect.gameClass(mc, "net.minecraft.client.gui.components.toasts.ToastManager");
                toast.getMethod("add", manager, id, component, component).invoke(null, Reflect.call(mc, "toastManager"),
                        id.getConstructor().newInstance(), GameAccess.text(mc, title), GameAccess.text(mc, body));
                return null;
            });
        });
    }

    private Object requireMinecraft() {
        Object mc = minecraft;
        if (mc == null) {
            throw new IllegalStateException("the client has not started yet");
        }
        return mc;
    }

    /** Runs now on the client thread, else hands it to the game's own executor ({@code Minecraft.execute}). */
    void onClientThread(Runnable task) {
        Object mc = requireMinecraft();
        if (Thread.currentThread() == clientThread) {
            task.run();
            return;
        }
        GameAccess.unchecked("Minecraft.execute", () -> Reflect.call(mc, "execute", task));
    }
}
