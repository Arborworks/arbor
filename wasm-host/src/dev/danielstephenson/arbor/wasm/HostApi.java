package dev.danielstephenson.arbor.wasm;

import java.util.List;

/**
 * Everything the wasm ABI can reach, as a small interface of plain Java types, so {@link WasmMod} is testable
 * without a game. {@link WasmHostMod} implements it on top of the public Arbor api.
 */
public interface HostApi {
    void log(String message);

    /** Registers {@code /name}; the host later calls the module's {@code on_command(id)}. */
    void registerCommand(String name, int id);

    /** Subscribes to an event kind, see {@link WasmMod#EVENT_BEFORE_EXPLOSION}. */
    void subscribe(int event);

    /** What the current call is about: set by the host around each call into the module. */
    interface Call {
        void reply(String message);

        String senderName();
    }

    /** The explosion of the current call (live blocks, cancel). */
    interface Explosion {
        int center(int axis);

        List<int[]> blocks();

        void cancel();

        void removeBlocks(java.util.Set<Integer> indexes);
    }
}
