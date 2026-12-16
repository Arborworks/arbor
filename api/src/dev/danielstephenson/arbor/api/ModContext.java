package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * What the loader hands a mod. One API for both sides: events of the other side never fire.
 *
 * @since 0.1.0
 */
public interface ModContext {
    ModLogger logger();

    /** Server events. */
    Events events();

    /** Client events. */
    ClientEvents clientEvents();

    /** Server commands (registrations are ignored on the client). */
    Commands commands();

    /**
     * A file from this mod's own jar (an image, for {@link Ui#image(ModContext, String, int, int)}), or {@code null}
     * when the jar has no such file. The path is relative to the jar root ({@code assets/arrow.png}); {@code ..},
     * a leading {@code /} and directories give {@code null}. Files over 4 MiB give {@code null} too. Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default byte[] resource(String path) {
        throw new UnsupportedOperationException("ModContext.resource needs Arbor 0.7.0 or later");
    }

    /** This mod's config file. */
    ModConfig config();

    /** Which side this mod instance runs on: SERVER or CLIENT. */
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

    /**
     * This mod's values inside one online player's own save, written together with their inventory (see {@link PlayerSave}).
     * Never throws; on an older Arbor or a game that cannot do it, the result's {@link PlayerSave#supported()} is false.
     * Needs Arbor 0.9.0 or later (an older Arbor does not have the method).
     *
     * @since 0.9.0
     */
    default PlayerSave playerSave(Player player) { return PlayerSave.UNSUPPORTED; }

    /**
     * This mod's data for one entity, by uuid: a side file ({@code arbor-data/<mod id>/entities/<uuid>.properties}),
     * never the entity's own saved data, so removing the mod leaves ordinary vanilla mobs. It survives restarts and
     * chunk unloads, works for an entity that is not loaded, and is deleted by Arbor when the entity is removed
     * for good ({@link Events#onEntityRemove}); a record left behind by a removal Arbor did not see (the mod was
     * off) is harmless and can be found with {@link #knownEntities()}. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default DataStore entityData(java.util.UUID entity) {
        throw new UnsupportedOperationException("entityData needs Arbor 0.8.0 or later");
    }

    /**
     * The entities this mod keeps {@link #entityData} for: one uuid per entity whose data is not empty. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default java.util.Set<java.util.UUID> knownEntities() {
        throw new UnsupportedOperationException("knownEntities needs Arbor 0.8.0 or later");
    }

    /**
     * One more data file for this mod, by name ({@code arbor-data/<mod id>/<name>.properties}): split large
     * data (claims, records) from {@link #serverData()} so each save writes only its own file. A name is
     * 1 to 64 of {@code a-z 0-9 _ -}; {@code "server"} is the same store as {@link #serverData()}.
     * The same name always returns the same store.
     */
    default DataStore data(String name) { throw new UnsupportedOperationException("no named data in this context"); }

    /**
     * The players this mod keeps {@link #playerData} for (online or not): one UUID per player whose data is
     * not empty, so a mod can visit every player it knows, e.g. for offline upkeep. Names: {@link Server#playerId}.
     */
    default java.util.Set<java.util.UUID> knownPlayers() { return java.util.Set.of(); }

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
