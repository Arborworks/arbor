package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Side;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Picks the hook table once the game version is known, then hands every class to the real
 * {@code HookTransformer}. The version is read through the class loader of the classes being
 * loaded, the game's own loader (on the server the bundler loads the game in a loader of its own,
 * which the agent cannot see from premain), the first time that loader can see version.json.
 *
 * <p>An unknown version, or no version.json at all, means: one loud log line, no hooks, and the
 * game runs exactly as without mc-lathe. Never an exception into the game.
 */
final class VersionedTransformer implements ClassFileTransformer {
    private final Side side;
    private final Function<List<HookPoint>, ClassFileTransformer> factory;
    private final Consumer<String> onVersion;
    private volatile boolean resolved;
    private volatile ClassFileTransformer delegate;

    VersionedTransformer(Side side, Function<List<HookPoint>, ClassFileTransformer> factory, Consumer<String> onVersion) {
        this.side = side;
        this.factory = factory;
        this.onVersion = onVersion;
    }

    /** Resolves right away if {@code version} is already known (e.g. read in premain). */
    void resolve(String version) {
        synchronized (this) {
            if (resolved) {
                return;
            }
            resolved = true;
        }
        onVersion.accept(version);
        Optional<HookTables.Table> table = HookTables.forVersion(version, side);
        if (table.isEmpty()) {
            ModLoader.log("UNSUPPORTED game version " + version + " (" + side + "): no hooks, the game runs"
                    + " unchanged; this mc-lathe supports " + HookTables.supported());
            return;
        }
        try {
            delegate = factory.apply(table.get().hooks());
            ModLoader.log("game version " + version + " -> hook table " + table.get().name()
                    + " (" + table.get().hooks().size() + " hooks)");
        } catch (RuntimeException | LinkageError e) {
            ModLoader.log("could not start the hook transformer, no hooks: " + e);
        }
    }

    boolean resolved() {
        return resolved;
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> redefining,
                            ProtectionDomain domain, byte[] bytes) {
        if (!resolved && loader != null) {
            // Only loaders that can see version.json settle the question; JDK classes go by first.
            GameVersion.read(loader).ifPresent(this::resolve);
        }
        ClassFileTransformer d = delegate;
        if (d == null) {
            return null;
        }
        try {
            return d.transform(loader, className, redefining, domain, bytes);
        } catch (Throwable t) {
            ModLoader.log("could not transform " + className + ", loading it unchanged: " + t);
            return null;
        }
    }
}
