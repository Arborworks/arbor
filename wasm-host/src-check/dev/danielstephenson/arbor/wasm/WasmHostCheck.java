package dev.danielstephenson.arbor.wasm;

import java.util.ArrayList;
import java.util.List;

/**
 * No-game checks of the wasm host: an infinite loop is stopped by the fuel limit (and, with plenty of fuel, by the
 * time limit) without hanging the caller, is logged, and the module is disabled after its strikes; a module that is
 * fine keeps working. The modules are hand-assembled bytes, so no compiler is needed.
 */
public final class WasmHostCheck {
    /** (module (func (export "on_load") (loop (br 0)))) */
    static final byte[] LOOP = {
        0, 'a', 's', 'm', 1, 0, 0, 0,
        1, 4, 1, 0x60, 0, 0,                                   // type: () -> ()
        3, 2, 1, 0,                                            // one function of that type
        7, 11, 1, 7, 'o', 'n', '_', 'l', 'o', 'a', 'd', 0, 0,  // export on_load = func 0
        10, 9, 1, 7, 0, 3, 0x40, 0x0c, 0, 0x0b, 0x0b          // body: loop; br 0; end; end
    };
    /** (module (func (export "on_load"))) : returns at once */
    static final byte[] NOP = {
        0, 'a', 's', 'm', 1, 0, 0, 0,
        1, 4, 1, 0x60, 0, 0,
        3, 2, 1, 0,
        7, 11, 1, 7, 'o', 'n', '_', 'l', 'o', 'a', 'd', 0, 0,
        10, 4, 1, 2, 0, 0x0b
    };

    static final class Log implements HostApi {
        final List<String> lines = new ArrayList<>();

        @Override
        public void log(String message) {
            lines.add(message);
            System.out.println("  log: " + message);
        }

        @Override
        public void registerCommand(String name, int id) {
        }

        @Override
        public void subscribe(int event) {
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
        System.out.println("ok: " + what);
    }

    public static void main(String[] args) {
        // 1. fuel: the loop is cut off after 100k instructions, long before the (generous) time limit
        Log log = new Log();
        WasmMod loop = new WasmMod("loop", LOOP, new Limits(100_000, 60_000, 16, 2), log);
        long t0 = System.nanoTime();
        check(!loop.load(), "an infinite loop is stopped (fuel)");
        long ms = (System.nanoTime() - t0) / 1_000_000;
        check(ms < 5_000, "the fuel stop is quick (" + ms + " ms)");
        check(log.lines.size() == 1 && log.lines.get(0).contains("out of fuel") && log.lines.get(0).contains("strike 1/2"),
                "the stop is logged with the strike count");
        check(!loop.disabled(), "one strike does not disable the mod");
        check(!loop.load(), "a second run is stopped too");
        check(loop.disabled() && log.lines.get(log.lines.size() - 1).contains("disabled after 2 strikes"), "two strikes disable the mod, logged");
        int before = log.lines.size();
        check(!loop.load() && log.lines.size() == before, "a disabled mod is not run again");

        // 2. wall clock: unlimited fuel, a 50 ms budget
        Log log2 = new Log();
        WasmMod slow = new WasmMod("slow", LOOP, new Limits(Long.MAX_VALUE, 50, 16, 3), log2);
        t0 = System.nanoTime();
        check(!slow.load(), "an infinite loop is stopped (time)");
        ms = (System.nanoTime() - t0) / 1_000_000;
        check(ms < 5_000 && log2.lines.get(0).contains("over time"), "the time stop is logged and quick (" + ms + " ms)");

        // 3. a well-behaved module runs, and keeps running
        Log log3 = new Log();
        WasmMod fine = new WasmMod("fine", NOP, Limits.DEFAULT, log3);
        check(fine.load() && fine.load() && fine.strikes() == 0 && log3.lines.isEmpty(), "a well-behaved module is not touched");

        // 4. garbage is rejected with an exception the host logs, not accepted
        boolean threw = false;
        try {
            new WasmMod("junk", new byte[] {1, 2, 3}, Limits.DEFAULT, log3);
        } catch (RuntimeException e) {
            threw = true;
        }
        check(threw, "a file that is not wasm is rejected");
        System.out.println("wasm host checks: PASS");
    }
}
