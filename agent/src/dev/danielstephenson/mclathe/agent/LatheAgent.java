package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Side;
import dev.danielstephenson.mclathe.bridge.LatheBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;

/**
 * Entry point, one jar for both sides:
 * <pre>
 *   server: java -javaagent:mc-lathe-agent.jar[=&lt;mods dir&gt;] -jar server.jar nogui
 *   client: add -javaagent:/abs/path/mc-lathe-agent.jar=&lt;game dir&gt;/mods to the client's JVM arguments
 * </pre>
 * The side is detected from the class path (the client's main class is on it, the server bundler's
 * is not); {@code -Dmclathe.side=client|server} overrides it.
 *
 * <p>The manifest's {@code Boot-Class-Path} puts mc-lathe-bridge.jar on the bootstrap class path
 * before this runs, so game classes can resolve {@link LatheBridge}.
 */
public final class LatheAgent {
    static final String TRANSFORMER = "dev.danielstephenson.mclathe.agent.HookTransformer";
    static final String CLIENT_MAIN = "net/minecraft/client/main/Main.class";

    private LatheAgent() {}

    public static void premain(String args, Instrumentation inst) throws Exception {
        Path modsDir = Path.of(args == null || args.isBlank() ? "mods" : args);
        Side side = detectSide();
        ModLoader.log("mc-lathe agent starting on Java " + Runtime.version() + " (" + side + ")");

        CommandRegistry commands = new CommandRegistry();
        EventBus bus = new EventBus(commands);
        ModLoader loader = new ModLoader(modsDir, side, bus, commands);
        List<String> mods = loader.loadAll();
        registerBuiltins(commands, mods);
        LatheBridge.install(bus);

        List<HookPoint> hooks = side == Side.CLIENT ? HookPoint.CLIENT_26_3 : HookPoint.SERVER_26_3;
        ClassFileTransformer transformer = (ClassFileTransformer) Class.forName(TRANSFORMER)
                .getConstructor(List.class)
                .newInstance(hooks);
        inst.addTransformer(transformer);
        ModLoader.log(mods.size() + " mod(s) loaded; " + hooks.size() + " " + side + " hook(s) registered");
    }

    static Side detectSide() {
        String forced = System.getProperty("mclathe.side", "");
        if (forced.equalsIgnoreCase("client")) {
            return Side.CLIENT;
        }
        if (forced.equalsIgnoreCase("server")) {
            return Side.SERVER;
        }
        return ClassLoader.getSystemResource(CLIENT_MAIN) != null ? Side.CLIENT : Side.SERVER;
    }

    /** {@code /lathe}: lists the loaded mods. */
    static void registerBuiltins(CommandRegistry commands, List<String> mods) {
        commands.forMod("mc-lathe").register("lathe", sender ->
                sender.reply("mc-lathe: " + mods.size() + " mod(s) loaded: " + String.join(", ", mods)));
    }
}
