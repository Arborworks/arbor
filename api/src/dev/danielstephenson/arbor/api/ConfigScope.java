package dev.danielstephenson.arbor.api;

/**
 * Whose value a config key is, declared with {@link ModConfig#declare}.
 *
 * <ul>
 *   <li>{@link #PERSONAL}: each player's own value (the default for every key); never sent anywhere.</li>
 *   <li>{@link #SHARED}: the server's value is the one that counts. While a player is joined to an Arbor server
 *       that runs the same mod with the key declared shared, the mod sees the server's value (in memory only;
 *       the player's own file is never written) and gets {@link ArborMod#onConfigChanged}. On leaving the server
 *       the player's own value is back, and {@code onConfigChanged} is called again.</li>
 * </ul>
 */
public enum ConfigScope {
    PERSONAL,
    SHARED
}
