package dev.danielstephenson.mclathe.bridge;

/**
 * The only class that game code calls. It lives on the bootstrap class path, because the server's
 * bundler loads game classes in a URLClassLoader whose parent is the platform loader: classes on the
 * application class path (the agent jar) are invisible to game code, bootstrap classes are not.
 * (On the client the game is on the application class path; the bootstrap path works there too.)
 *
 * <p>It depends on java.base only. The agent installs the sink at startup; until then, events are
 * dropped. Nothing here ever throws into game code.
 */
public final class LatheBridge {

    /** Receives every event. {@code b} is null for one-subject events. */
    @FunctionalInterface
    public interface Sink {
        void accept(String event, Object a, Object b);

        /** A cancellable event: true if a listener cancelled it. The default never cancels. */
        default boolean cancelled(String event, Object a, Object b) {
            accept(event, a, b);
            return false;
        }
    }

    private static volatile Sink sink;

    private LatheBridge() {}

    /** Called once by the agent. */
    public static void install(Sink newSink) {
        sink = newSink;
    }

    /** Injected into game methods: {@code fire("server_tick", this)}. */
    public static void fire(String event, Object subject) {
        fire(event, subject, null);
    }

    /** Injected into game methods with two subjects, e.g. {@code fire("chat_message", this, message)}. */
    public static void fire(String event, Object a, Object b) {
        Sink s = sink;
        if (s == null) {
            return;
        }
        try {
            s.accept(event, a, b);
        } catch (Throwable t) {
            // Never let a hook break the game.
            System.err.println("[mc-lathe] hook " + event + " failed: " + t);
        }
    }

    /**
     * Injected at the entry of a method that can refuse an action:
     * {@code if (LatheBridge.cancel("before_chat", this, message)) return;} (or {@code return false;}).
     * Fail-safe: with no sink, or if anything throws, the answer is false and the game goes on as usual.
     */
    public static boolean cancel(String event, Object a, Object b) {
        Sink s = sink;
        if (s == null) {
            return false;
        }
        try {
            return s.cancelled(event, a, b);
        } catch (Throwable t) {
            System.err.println("[mc-lathe] hook " + event + " failed, not cancelling: " + t);
            return false;
        }
    }

    /** Injected before {@code ireturn} of a boolean method; the result stays on the stack. */
    public static void fireIfTrue(boolean result, String event, Object subject) {
        if (result) {
            fire(event, subject, null);
        }
    }

    /** Two-subject form of {@link #fireIfTrue(boolean, String, Object)}. */
    public static void fireIfTrue(boolean result, String event, Object a, Object b) {
        if (result) {
            fire(event, a, b);
        }
    }
}
