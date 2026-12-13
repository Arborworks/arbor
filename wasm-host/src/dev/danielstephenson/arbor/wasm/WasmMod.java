package dev.danielstephenson.arbor.wasm;

import com.dylibso.chicory.runtime.ExecutionListener;
import com.dylibso.chicory.runtime.HostFunction;
import com.dylibso.chicory.runtime.ImportValues;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.Memory;
import com.dylibso.chicory.wasm.Parser;
import com.dylibso.chicory.wasm.WasmModule;
import com.dylibso.chicory.wasm.types.FunctionType;
import com.dylibso.chicory.wasm.types.MemoryLimits;
import com.dylibso.chicory.wasm.types.ValType;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One loaded wasm mod: the module, its instance, the host functions it may import (module name "arbor", see
 * docs/design/polyglot.md for the ABI), and the limits every call runs under. Calls happen on the server thread
 * only. A module that goes over a limit or traps is stopped for that call, logged, and disabled after
 * {@link Limits#maxStrikes()} strikes; the game and other mods carry on.
 */
public final class WasmMod {
    public static final int ABI_VERSION = 1;
    public static final int EVENT_BEFORE_EXPLOSION = 1;

    /** Thrown inside the interpreter when a call runs out of fuel or time. */
    static final class LimitExceeded extends RuntimeException {
        private static final long serialVersionUID = 1L;

        LimitExceeded(String message) {
            super(message, null, false, false);
        }
    }

    private final String id;
    private final HostApi host;
    private final Limits limits;
    private final Instance instance;
    private HostApi.Call call;
    private HostApi.Explosion explosion;
    private List<int[]> blockSnapshot;
    private Set<Integer> removed;
    private long fuelLeft;
    private long deadlineNanos;
    private int strikes;
    private boolean disabled;

    public WasmMod(String id, byte[] wasm, Limits limits, HostApi host) {
        this.id = id;
        this.host = host;
        this.limits = limits;
        fuelLeft = limits.fuel();   // instantiation (data segments, start) is metered too
        deadlineNanos = System.nanoTime() + limits.timeMillis() * 1_000_000L;
        WasmModule module = Parser.parse(wasm);
        ExecutionListener meter = (instruction, stack) -> {
            if (--fuelLeft < 0) {
                throw new LimitExceeded("out of fuel (" + limits.fuel() + " instructions)");
            }
            if ((fuelLeft & 0x3FF) == 0 && System.nanoTime() > deadlineNanos) {
                throw new LimitExceeded("over time (" + limits.timeMillis() + " ms)");
            }
        };
        this.instance = Instance.builder(module)
                .withMemoryLimits(new MemoryLimits(1, limits.maxMemoryPages()))   // memory cap (grow past it fails)
                .withUnsafeExecutionListener(meter)
                .withImportValues(ImportValues.builder().addFunction(functions()).build())
                .withStart(false)
                .build();
        Integer abi = optionalI32("abi_version");
        if (abi != null && abi != ABI_VERSION) {
            throw new IllegalArgumentException("mod " + id + " has ABI version " + abi + ", this host speaks " + ABI_VERSION);
        }
    }

    public String id() {
        return id;
    }

    public boolean disabled() {
        return disabled;
    }

    public int strikes() {
        return strikes;
    }

    private Integer optionalI32(String export) {
        if (!hasExport(export)) {
            return null;
        }
        var kind = exportKind(export);
        // AssemblyScript's `export const abi_version = 1` is a global; other toolchains export a function.
        return kind == com.dylibso.chicory.wasm.types.ExternalType.GLOBAL
                ? (int) instance.exports().global(export).getValue()
                : (int) instance.export(export).apply()[0];
    }

    private boolean hasExport(String export) {
        return exportKind(export) != null;
    }

    private com.dylibso.chicory.wasm.types.ExternalType exportKind(String export) {
        var section = instance.module().exportSection();
        for (int i = 0; i < section.exportCount(); i++) {
            if (section.getExport(i).name().equals(export)) {
                return section.getExport(i).exportType();
            }
        }
        return null;
    }

    /** Runs {@code on_load} (if exported). Returns false when it failed or the module is disabled. */
    public boolean load() {
        return run("on_load", null, null, new long[0]);
    }

    /** {@code on_command(id)} with this sender. */
    public void command(int commandId, HostApi.Call sender) {
        run("on_command", sender, null, new long[] {commandId});
    }

    /** {@code on_before_explosion()}; the module may cancel or remove blocks through the host functions. */
    public void beforeExplosion(HostApi.Explosion e) {
        run("on_before_explosion", null, e, new long[0]);
    }

    private boolean run(String export, HostApi.Call sender, HostApi.Explosion e, long[] args) {
        if (disabled) {
            return false;
        }
        if (!hasExport(export)) {
            return true;
        }
        call = sender;
        explosion = e;
        removed = new HashSet<>();
        fuelLeft = limits.fuel();
        deadlineNanos = System.nanoTime() + limits.timeMillis() * 1_000_000L;
        try {
            instance.export(export).apply(args);
            if (e != null && !removed.isEmpty()) {
                e.removeBlocks(removed);
            }
            return true;
        } catch (RuntimeException ex) {
            Throwable cause = ex;
            while (cause.getCause() != null && !(cause instanceof LimitExceeded)) {
                cause = cause.getCause();
            }
            strikes++;
            host.log("wasm mod " + id + " stopped in " + export + ": " + (cause instanceof LimitExceeded ? cause.getMessage() : cause)
                    + " (strike " + strikes + "/" + limits.maxStrikes() + ")");
            if (strikes >= limits.maxStrikes()) {
                disabled = true;
                host.log("wasm mod " + id + " disabled after " + strikes + " strikes");
            }
            return false;
        } finally {
            call = null;
            explosion = null;
            blockSnapshot = null;
            removed = null;
        }
    }

    private String str(Instance inst, long ptr, long len) {
        if (len < 0 || len > 65536) {
            throw new IllegalArgumentException("string length " + len);
        }
        return new String(inst.memory().readBytes((int) ptr, (int) len), StandardCharsets.UTF_8);
    }

    private HostFunction[] functions() {
        ValType i32 = ValType.I32;
        FunctionType v2 = FunctionType.of(List.of(i32, i32), List.of());
        return new HostFunction[] {
            // AssemblyScript modules import env.abort(message, file, line, column) for failed asserts and traps.
            new HostFunction("env", "abort", FunctionType.of(List.of(i32, i32, i32, i32), List.of()), (inst, a) -> {
                throw new IllegalStateException("module aborted (line " + a[2] + ", column " + a[3] + ")");
            }),
            new HostFunction("arbor", "log", v2, (inst, a) -> {
                host.log("[" + id + "] " + str(inst, a[0], a[1]));
                return null;
            }),
            new HostFunction("arbor", "command_register", FunctionType.of(List.of(i32, i32, i32), List.of()), (inst, a) -> {
                host.registerCommand(str(inst, a[0], a[1]), (int) a[2]);
                return null;
            }),
            new HostFunction("arbor", "reply", v2, (inst, a) -> {
                requireCall().reply(str(inst, a[0], a[1]));
                return null;
            }),
            new HostFunction("arbor", "sender_name", FunctionType.of(List.of(i32, i32), List.of(i32)), (inst, a) -> {
                byte[] name = requireCall().senderName().getBytes(StandardCharsets.UTF_8);
                int n = (int) Math.min(name.length, Math.max(0, a[1]));
                inst.memory().write((int) a[0], name, 0, n);
                return new long[] {n};
            }),
            new HostFunction("arbor", "event_subscribe", FunctionType.of(List.of(i32), List.of()), (inst, a) -> {
                host.subscribe((int) a[0]);
                return null;
            }),
            new HostFunction("arbor", "explosion_center", FunctionType.of(List.of(i32), List.of(i32)), (inst, a) ->
                    new long[] {requireExplosion().center((int) a[0])}),
            new HostFunction("arbor", "explosion_block_count", FunctionType.returning(i32), (inst, a) ->
                    new long[] {snapshot().size()}),
            new HostFunction("arbor", "explosion_block", FunctionType.of(List.of(i32, i32), List.of(i32)), (inst, a) -> {
                List<int[]> blocks = snapshot();
                return new long[] {blocks.get((int) a[0])[(int) a[1]]};
            }),
            new HostFunction("arbor", "explosion_remove_block", FunctionType.accepting(i32), (inst, a) -> {
                requireExplosion();
                removed.add((int) a[0]);
                return null;
            }),
            new HostFunction("arbor", "explosion_cancel", FunctionType.empty(), (inst, a) -> {
                requireExplosion().cancel();
                return null;
            }),
        };
    }

    private HostApi.Call requireCall() {
        if (call == null) {
            throw new IllegalStateException("no command is running");
        }
        return call;
    }

    /** The blocks of the current blast, read once per call so a guest loop over them stays linear. */
    private List<int[]> snapshot() {
        if (blockSnapshot == null) {
            blockSnapshot = requireExplosion().blocks();
        }
        return blockSnapshot;
    }

    private HostApi.Explosion requireExplosion() {
        if (explosion == null) {
            throw new IllegalStateException("no explosion event is running");
        }
        return explosion;
    }

    /** For tests: the module's linear memory. */
    Memory memory() {
        return instance.memory();
    }
}
