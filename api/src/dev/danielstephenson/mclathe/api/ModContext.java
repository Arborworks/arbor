package dev.danielstephenson.mclathe.api;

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

    /** Ids of all loaded mods, in load order (a live view: complete once loading has finished). */
    List<String> loadedMods();
}
