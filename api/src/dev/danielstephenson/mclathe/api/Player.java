package dev.danielstephenson.mclathe.api;

/** A version-independent view of a player. */
public interface Player {
    String name();

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
