package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;

/**
 * Entry point, one jar for both sides:
 * <pre>
 *   server: java -javaagent:arbor-agent.jar[=&lt;mods dir&gt;] -jar server.jar nogui
 *   client: add -javaagent:/abs/path/arbor-agent.jar=&lt;game dir&gt;/mods to the client's JVM arguments
 * </pre>
 * The side is detected from the class path (the client's main class is on it, the server bundler's
 * is not); {@code -Darbor.side=client|server} overrides it.
 *
 * <p>The manifest's {@code Boot-Class-Path} puts arbor-bridge.jar on the bootstrap class path
 * before this runs, so game classes can resolve {@link ArborBridge}.
 */
public final class ArborAgent {
    static final String TRANSFORMER = "dev.danielstephenson.arbor.agent.HookTransformer";
    static final String CLIENT_MAIN = "net/minecraft/client/main/Main.class";

    private ArborAgent() {}

    public static void premain(String args, Instrumentation inst) throws Exception {
        Path modsDir = Path.of(args == null || args.isBlank() ? "mods" : args);
        Side side = detectSide();
        ModLoader.log("arbor agent starting on Java " + Runtime.version() + " (" + side + ")");

        // Known before mods load, so onLoad can read context.gameVersion().
        GameVersion.read(null).ifPresent(GAME_VERSION::set);
        CommandRegistry commands = new CommandRegistry();
        EventBus bus = new EventBus(commands);
        ModLoader loader = new ModLoader(modsDir, side, bus, commands);
        List<String> mods = loader.loadAll();
        registerBuiltins(commands, mods);
        ArborBridge.install(bus);

        // The hook table depends on the game version (version.json in the game jar). The system loader
        // sees it on both sides today (the server bundler jar and the client jar carry one); if it
        // does not, the transformer reads it through the game's own loader on the first game class.
        VersionedTransformer transformer = new VersionedTransformer(side, ArborAgent::hookTransformer,
                GAME_VERSION::set);
        GameVersion.read(null).ifPresent(transformer::resolve);
        inst.addTransformer(transformer);
        ModLoader.log(mods.size() + " mod(s) loaded"
                + (transformer.resolved() ? "" : "; game version not known yet, hook table picked on first game class"));
    }

    /** The detected game version ("26.3"), or null until it is known. */
    static final java.util.concurrent.atomic.AtomicReference<String> GAME_VERSION =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** The Java 25 HookTransformer, loaded by name so this class still loads on an older JDK. */
    static ClassFileTransformer hookTransformer(List<HookPoint> hooks) {
        try {
            return (ClassFileTransformer) Class.forName(TRANSFORMER).getConstructor(List.class).newInstance(hooks);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("HookTransformer unavailable: " + e, e);
        }
    }

    static Side detectSide() {
        String forced = System.getProperty("arbor.side", "");
        if (forced.equalsIgnoreCase("client")) {
            return Side.CLIENT;
        }
        if (forced.equalsIgnoreCase("server")) {
            return Side.SERVER;
        }
        return ClassLoader.getSystemResource(CLIENT_MAIN) != null ? Side.CLIENT : Side.SERVER;
    }

    /** {@code /arbor}: lists the loaded mods. */
    static void registerBuiltins(CommandRegistry commands, List<String> mods) {
        commands.forMod("arbor").register("arbor", sender ->
                sender.reply("arbor: " + mods.size() + " mod(s) loaded: " + String.join(", ", mods)));
    }
}
