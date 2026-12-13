package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.net.URISyntaxException;
import java.nio.file.Files;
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
 * before this runs, so game classes can resolve {@code ArborBridge}.
 */
public final class ArborAgent {
    static final String TRANSFORMER = "dev.danielstephenson.arbor.agent.HookTransformer";
    static final String CLIENT_MAIN = "net/minecraft/client/main/Main.class";

    private ArborAgent() {}

    // Everything that touches a bridge class lives in ArborBoot: the JVM verifies this class when it
    // calls premain, and verification would load the bridge's types before the check below could run.
    public static void premain(String args, Instrumentation inst) throws Exception {
        // First, before anything touches a bridge class: a missing bridge jar otherwise dies as a bare
        // NoClassDefFoundError.
        Path agentJar = agentJarPath();
        Path missing = agentJar == null ? null : missingBridge(agentJar);
        if (missing != null) {
            String message = missing + " not found. arbor-agent.jar loads the bridge through Boot-Class-Path,"
                    + " so put arbor-bridge.jar next to arbor-agent.jar (both come from the same release).";
            System.err.println("[arbor] " + message);
            throw new IllegalStateException(message);
        }
        ArborBoot.start(args, inst);
    }

    /** The bridge jar the manifest's Boot-Class-Path expects beside {@code agentJar}, or null if it is there. */
    static Path missingBridge(Path agentJar) {
        Path bridge = agentJar.resolveSibling("arbor-bridge.jar");
        return Files.isRegularFile(bridge) ? null : bridge;
    }

    /** The jar this agent was loaded from, or null when that is not a file (then the check is skipped). */
    private static Path agentJarPath() {
        try {
            var source = ArborAgent.class.getProtectionDomain().getCodeSource();
            return source == null ? null : Path.of(source.getLocation().toURI()).toAbsolutePath();
        } catch (URISyntaxException | RuntimeException e) {
            return null;
        }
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
        registerBuiltins(commands, mods, null);
    }

    /**
     * {@code /arbor} lists the mods; with {@code admin}: {@code /arbor settings} lists the shared config values,
     * {@code /arbor settings resend} pushes them to joined Arbor clients, {@code /arbor settings reload} re-reads the
     * config files first (operators, level 3; the console always may).
     */
    static void registerBuiltins(CommandRegistry commands, List<String> mods, SettingsAdmin admin) {
        dev.danielstephenson.arbor.api.CommandBuilder builder = commands.forMod("arbor").command("arbor");
        if (admin != null) {
            builder.literal("settings", c -> {
                c.permission(3);
                c.literal("resend", r -> r.executes(sender -> {
                    admin.resend();
                    sender.reply("arbor: shared settings sent to joined Arbor clients");
                }));
                c.literal("reload", r -> r.executes(sender -> {
                    int changed = admin.reload();
                    admin.resend();
                    sender.reply("arbor: config files re-read (" + changed + " shared value(s) changed), sent to joined Arbor clients");
                }));
                c.executes(sender -> {
                    List<String> lines = admin.lines();
                    sender.reply("arbor: " + lines.size() + " shared setting(s)" + (lines.isEmpty() ? "" : ":"));
                    lines.forEach(l -> sender.reply("  " + l));
                });
            });
        }
        builder.executes(sender -> sender.reply("arbor: " + mods.size() + " mod(s) loaded: " + String.join(", ", mods)));
    }
}
