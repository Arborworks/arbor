package dev.danielstephenson.arbor.api;

import java.util.Optional;
import java.util.Set;

/**
 * Small values kept <b>inside the player's own save</b>, so they are written by the same save as the player's
 * inventory. Use it for a receipt that must agree with an item change ("I took 5 coins and the purse is now 70"):
 * a {@link DataStore} write reaches the disk at once, the inventory only at the game's next player save, and a crash
 * between the two duplicates or loses items. A value set here in the same tick as the inventory change is either in the
 * saved player together with that change, or neither is.
 *
 * <p>Writes are in memory only; the game writes them whenever it saves the player (autosave, leaving, stopping). There is
 * no way to read what is on disk, and nothing forces a save except {@link #flush()}. After a crash or a restored world backup the saved
 * values are those of the last player save, which is the point: compare them with the mod's side file on join.
 *
 * <p><b>Removal safety.</b> The values are stored as scoreboard tags named {@code arbor:<mod id>:<key>:<value>} (the
 * game's own {@code Tags} list in the player file). A game without Arbor loads such a player normally and keeps the
 * tags; {@code /tag <player> list} shows them and {@code /tag <player> remove <tag>} deletes one. Nothing else in the
 * player file is touched. A mod that is removed leaves its tags behind, which is harmless.
 *
 * <p>Limits (a bad key or value throws {@link IllegalArgumentException}): a key is 1 to 32 of {@code a-z 0-9 _ -};
 * a value is 0 to 200 of {@code A-Z a-z 0-9 _ . , + -}; at most 16 keys per mod and player. Not for large data.
 * Call on the server thread, with the {@link Player} of an online player. {@link #supported()} is false on a game
 * where tags cannot be reached (and in a context from an older Arbor): reads then answer empty and writes throw
 * {@link UnsupportedOperationException}, so a mod keeps its old behaviour.
 *
 * @since 0.9.0
 */
public interface PlayerSave {
    /** Whether this game keeps the values in the player's save. Check once before relying on the receipt. */
    boolean supported();

    /** The value, or empty if the key is not set (always empty when not {@link #supported()}). */
    Optional<String> get(String key);

    /** Sets the value (replacing the old one) in the player's data; saved with the next player save. */
    void set(String key, String value);

    /** Removes the key. */
    void remove(String key);

    /** The keys set now. */
    Set<String> keys();

    /**
     * Asks the game to write this player's own file (inventory, these values) to disk now, as it does at an autosave, and
     * returns whether the request was made. Best effort: the game does not say whether the disk write worked. Costs one
     * small file write, so call it after a change that matters (a purse), not every tick. Server thread only. False when
     * not {@link #supported()} or the game offers no way.
     */
    default boolean flush() { return false; }

    /** A store that is not supported anywhere: reads are empty, writes throw. */
    PlayerSave UNSUPPORTED = new PlayerSave() {
        @Override public boolean supported() { return false; }
        @Override public Optional<String> get(String key) { return Optional.empty(); }
        @Override public void set(String key, String value) {
            throw new UnsupportedOperationException("PlayerSave needs Arbor 0.9.0 or later and a game version that supports it");
        }
        @Override public void remove(String key) { throw new UnsupportedOperationException("PlayerSave is not supported"); }
        @Override public Set<String> keys() { return Set.of(); }
    };
}
