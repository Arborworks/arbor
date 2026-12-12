package dev.danielstephenson.arbor.bridge;

/**
 * The only class that game code calls. It lives on the bootstrap class path, because the server's
 * bundler loads game classes in a URLClassLoader whose parent is the platform loader: classes on the
 * application class path (the agent jar) are invisible to game code, bootstrap classes are not.
 * (On the client the game is on the application class path; the bootstrap path works there too.)
 *
 * <p>It depends on java.base only. The agent installs the sink at startup; until then, events are
 * dropped. Nothing here ever throws into game code.
 */
public final class ArborBridge {

    /** Receives every event. {@code b} is null for one-subject events. */
    @FunctionalInterface
    public interface Sink {
        void accept(String event, Object a, Object b);

        /** A cancellable event: true if a listener cancelled it. The default never cancels. */
        default boolean cancelled(String event, Object a, Object b) {
            accept(event, a, b);
            return false;
        }

        /**
         * A value-returning event ({@link #wrapFunction}, {@link #rewriteArgs}): the answer, or null for "no change".
         * The default changes nothing.
         */
        default Object transform(String event, Object a, Object b) {
            return null;
        }
    }

    private static volatile Sink sink;

    private ArborBridge() {}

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
            System.err.println("[arbor] hook " + event + " failed: " + t);
        }
    }

    /**
     * Injected at the entry of a method that can refuse an action:
     * {@code if (ArborBridge.cancel("before_chat", this, message)) return;} (or {@code return false;}).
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
            System.err.println("[arbor] hook " + event + " failed, not cancelling: " + t);
            return false;
        }
    }

    /**
     * Injected after a call returning an int or boolean ({@code GATE_CALL}): the call's result comes back
     * unchanged, or 0 if a listener cancelled. Fail-safe like {@link #cancel}.
     */
    public static int gate(int result, String event, Object a, Object b) {
        return cancel(event, a, b) ? 0 : result;
    }

    /**
     * {@link #cancel} for an event that also has a float (a damage amount): the sink gets the second
     * subject as {@code Object[] {b, Float amount}}.
     */
    public static boolean cancelWithAmount(String event, Object a, Object b, float amount) {
        return cancel(event, a, new Object[] {b, amount});
    }

    /**
     * Injected before {@code areturn} of a method returning an object; the result stays on the
     * stack and is the first subject: {@code fire(event, result, extra)}.
     */
    public static void fireResult(Object result, String event, Object extra) {
        fire(event, result, extra);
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

    /**
     * Injected right after an {@code invokedynamic} that pushed a {@code Function} (a record codec's field
     * getter): the sink may answer with a wrapping Function; any other answer, or a failure, keeps the original.
     */
    @SuppressWarnings("unchecked")
    public static java.util.function.Function<Object, Object> wrapFunction(
            java.util.function.Function<Object, Object> original, String event) {
        Sink s = sink;
        if (s == null) {
            return original;
        }
        try {
            Object wrapped = s.transform(event, original, null);
            return wrapped instanceof java.util.function.Function<?, ?> f
                    ? (java.util.function.Function<Object, Object>) f : original;
        } catch (Throwable t) {
            System.err.println("[arbor] hook " + event + " failed, keeping the original: " + t);
            return original;
        }
    }

    /**
     * Injected at the entry of a method or constructor: the sink may change the elements of {@code args}
     * in place (they are stored back into the parameters). Always returns the same array.
     */
    public static Object[] rewriteArgs(String event, Object[] args) {
        Sink s = sink;
        if (s != null) {
            try {
                s.transform(event, args, null);
            } catch (Throwable t) {
                System.err.println("[arbor] hook " + event + " failed, arguments unchanged: " + t);
            }
        }
        return args;
    }
}
