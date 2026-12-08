package dev.danielstephenson.arbor.api;

import java.util.List;

/** What the loader hands a mod. One API for both sides: events of the other side never fire. */
public interface ModContext {
    ModLogger logger();

    /** Server events. */
    Events events();

    /** Client events. */
    ClientEvents clientEvents();

    /** Server commands (registrations are ignored on the client). */
    Commands commands();

    /** This mod's config file. */
    ModConfig config();

    Side side();

    /** The game version arbor detected ("26.3"), or "unknown" before it is known. */
    String gameVersion();

    /** The running server (players, broadcast, blocks). Its methods work once the server has started. */
    Server server();

    /** Tasks on the server thread, counted in ticks. */
    Scheduler scheduler();

    /** This mod's data for the whole server (side file, survives restarts). */
    DataStore serverData();

    /** This mod's data for one player, by UUID (side file, survives restarts; works while they are offline). */
    DataStore playerData(java.util.UUID player);

    /** Virtual content this mod defines: items backed by vanilla stand-ins (nothing is registered). */
    Content content();

    /** Ids of all loaded mods, in load order (a live view: complete once loading has finished). */
    List<String> loadedMods();

    /** Messages between this mod's server and client sides (see {@link Network}). */
    Network network();

    /** The arbor API version this loader implements (e.g. "0.2.0"). */
    default String arborVersion() { return "unknown"; }

    /** Descriptors of all loaded mods, in load order (a live view: complete once loading has finished). */
    default List<ModInfo> modInfos() { return List.of(); }

    /** The descriptor of one loaded mod, if it is loaded. */
    default java.util.Optional<ModInfo> modInfo(String id) {
        return modInfos().stream().filter(m -> m.id().equals(id)).findFirst();
    }

    /** Services between mods (see {@link Services}). */
    default Services services() { throw new UnsupportedOperationException("no services in this context"); }
}
