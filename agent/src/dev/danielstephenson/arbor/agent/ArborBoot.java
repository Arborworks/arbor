package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;

/** The agent's startup proper. Only loaded once {@link ArborAgent#premain} has found arbor-bridge.jar. */
final class ArborBoot {
    private ArborBoot() {}

    static void start(String args, Instrumentation inst) throws Exception {
        Path modsDir = Path.of(args == null || args.isBlank() ? "mods" : args);
        Side side = ArborAgent.detectSide();
        ModLoader.log("arbor agent starting on Java " + Runtime.version() + " (" + side + ")");

        ModSync sync = new ModSync(side, modsDir);
        sync.applyAtLaunch(); // before the mods load: a staged mod set goes in now, or one that never started is rolled back

        // Known before mods load, so onLoad can read context.gameVersion().
        GameVersion.read(null).ifPresent(ArborAgent.GAME_VERSION::set);
        CommandRegistry commands = new CommandRegistry();
        EventBus bus = new EventBus(commands);
        ModLoader loader = new ModLoader(modsDir, side, bus, commands);
        if (side == Side.CLIENT) {
            TreeTheme.shared().init(modsDir.toAbsolutePath().normalize().resolveSibling("config"));
        }
        List<String> mods = loader.loadAll();
        bus.modSync(sync);
        ArborAgent.registerBuiltins(commands, mods, loader::reloadConfig, loader.settingsAdmin(), bus.modRegistry(), side, sync);
        sync.startHttp();
        List<ModSet.Entry> set = sync.local();
        ModLoader.log("modsync: " + (side == Side.SERVER ? "client set" : "this client's set") + " fp " + ModSet.fingerprint(set)
                + " (" + set.size() + " mod(s) in " + sync.setDir().getFileName() + "/)"
                + (side == Side.SERVER ? ", policy " + sync.policy().wire() : ""));
        ArborBridge.install(bus);

        // The hook table depends on the game version (version.json in the game jar). The system loader
        // sees it on both sides today (the server bundler jar and the client jar carry one); if it
        // does not, the transformer reads it through the game's own loader on the first game class.
        VersionedTransformer transformer = new VersionedTransformer(side, ArborAgent::hookTransformer,
                ArborAgent.GAME_VERSION::set);
        GameVersion.read(null).ifPresent(transformer::resolve);
        inst.addTransformer(transformer);
        ModLoader.log(mods.size() + " mod(s) loaded"
                + (transformer.resolved() ? "" : "; game version not known yet, hook table picked on first game class"));
    }
}
