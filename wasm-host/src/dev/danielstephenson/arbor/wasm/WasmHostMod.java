package dev.danielstephenson.arbor.wasm;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.CommandSender;
import dev.danielstephenson.arbor.api.ExplosionEvent;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The WebAssembly host: loads every {@code mods/*.wasm} (the file name without the extension is the wasm mod's id)
 * and wires the ABI to the public Arbor api. Only the public api is used; nothing in the agent knows about wasm.
 * Limits come from {@code config/wasm-host.properties}: {@code fuel}, {@code time-ms}, {@code max-memory-pages},
 * {@code max-strikes}.
 */
public final class WasmHostMod implements ArborMod {
    @Override
    public String id() {
        return "wasm-host";
    }

    @Override
    public void onLoad(ModContext context) {
        ModLogger log = context.logger();
        Limits limits = new Limits(
                context.config().getInt("fuel", (int) Limits.DEFAULT.fuel()),
                context.config().getInt("time-ms", (int) Limits.DEFAULT.timeMillis()),
                context.config().getInt("max-memory-pages", Limits.DEFAULT.maxMemoryPages()),
                context.config().getInt("max-strikes", Limits.DEFAULT.maxStrikes()));
        Path dir = Path.of(context.config().get("mods-dir", "mods"));
        List<Path> files = new ArrayList<>();
        try (Stream<Path> s = Files.isDirectory(dir) ? Files.list(dir) : Stream.<Path>empty()) {
            s.filter(p -> p.getFileName().toString().endsWith(".wasm")).sorted().forEach(files::add);
        } catch (IOException e) {
            log.warn("cannot list " + dir + ": " + e);
        }
        List<WasmMod> explosionSubscribers = new ArrayList<>();
        List<WasmMod> mods = new ArrayList<>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            String id = name.substring(0, name.length() - ".wasm".length());
            WasmMod[] self = new WasmMod[1];
            HostApi api = new HostApi() {
                @Override
                public void log(String message) {
                    log.info("wasm " + message);
                }

                @Override
                public void registerCommand(String cmd, int cid) {
                    context.commands().command(cmd).executes(sender -> self[0].command(cid, call(sender)));
                }

                @Override
                public void subscribe(int event) {
                    if (event == WasmMod.EVENT_BEFORE_EXPLOSION) {
                        explosionSubscribers.add(self[0]);
                    } else {
                        throw new IllegalArgumentException("unknown event " + event);
                    }
                }
            };
            try {
                self[0] = new WasmMod(id, Files.readAllBytes(file), limits, api);
                mods.add(self[0]);
                if (self[0].load()) {
                    log.info("loaded wasm mod " + id + " (" + name + ")");
                }
            } catch (IOException | RuntimeException e) {
                log.warn("wasm mod " + id + " not loaded: " + e);
                explosionSubscribers.remove(self[0]);
            }
        }
        if (!explosionSubscribers.isEmpty()) {
            try {
                context.events().onBeforeExplosion(e -> {
                    for (WasmMod m : explosionSubscribers) {
                        m.beforeExplosion(explosion(e));
                    }
                });
            } catch (UnsupportedOperationException e) {
                log.warn("explosion events need a newer Arbor; wasm mods that subscribe to them get nothing");
            }
        }
        log.info(mods.size() + " wasm mod(s) found in " + dir);
    }

    private static HostApi.Call call(CommandSender sender) {
        return new HostApi.Call() {
            @Override
            public void reply(String message) {
                sender.reply(message);
            }

            @Override
            public String senderName() {
                return sender.name();
            }
        };
    }

    private static HostApi.Explosion explosion(ExplosionEvent e) {
        return new HostApi.Explosion() {
            @Override
            public int center(int axis) {
                return (int) Math.floor(axis == 0 ? e.center().x() : axis == 1 ? e.center().y() : e.center().z());
            }

            @Override
            public List<int[]> blocks() {
                List<int[]> out = new ArrayList<>();
                for (BlockPos p : e.blocks()) {
                    out.add(new int[] {p.x(), p.y(), p.z()});
                }
                return out;
            }

            @Override
            public void cancel() {
                e.cancel();
            }

            @Override
            public void removeBlocks(Set<Integer> indexes) {
                List<BlockPos> live = e.blocks();
                Set<BlockPos> drop = new HashSet<>();
                for (int i : indexes) {
                    if (i >= 0 && i < live.size()) {
                        drop.add(live.get(i));
                    }
                }
                live.removeAll(drop);   // HashSet lookup keeps big blasts linear
            }
        };
    }
}
