package dev.danielstephenson.arbor.api;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Messages between a server mod and a client mod over the game's own connection (custom payload
 * packets that vanilla clients and servers already ignore). Handlers run on the game thread.
 *
 * <p>Channel names: one or two segments of {@code [a-z0-9_.-]}, separated by {@code /}; start
 * them with your mod id, e.g. {@code "hello/ping"}. {@code "arbor/..."} is reserved. Size limits
 * come from the game: up to 32 KiB to the server, 1 MiB to a client.
 *
 * <p>Arbor says hello on every join: {@link #onPlayerReady} (server) and {@link #onServerReady}
 * (client) fire once both ends run Arbor. Sending to a player without Arbor sends nothing and
 * returns false, so vanilla players never see Arbor traffic.
 *
 * @since 0.1.0
 */
public interface Network {
    // ---- server side ----

    /** Messages from players on {@code channel}. */
    void onMessageFromPlayer(String channel, BiConsumer<Player, Message> handler);

    /** A player's client answered Arbor's hello: you can send to them now. */
    void onPlayerReady(Consumer<Player> listener);

    /** Whether this player's client runs Arbor (known once {@link #onPlayerReady} fired for them). */
    boolean hasArbor(Player player);

    /** Sends to one player; false if they do not run Arbor or the game refused. */
    boolean sendToPlayer(Player player, String channel, byte[] data);

    /** Like {@link #sendToPlayer(Player, String, byte[])}, with the text as UTF-8. */
    default boolean sendToPlayer(Player player, String channel, String text) {
        return sendToPlayer(player, channel, text.getBytes(StandardCharsets.UTF_8));
    }

    // ---- client side ----

    /** Messages from the server on {@code channel}. */
    void onMessageFromServer(String channel, Consumer<Message> handler);

    /** The server we joined runs Arbor (its hello arrived): you can send now. Gets the server's mod list. */
    void onServerReady(Consumer<java.util.List<String>> listener);

    /** Whether the server we are connected to runs Arbor. */
    boolean serverHasArbor();

    /** Sends to the server; false if not connected to an Arbor server or the game refused. */
    boolean sendToServer(String channel, byte[] data);

    /** Like {@link #sendToServer(String, byte[])}, with the text as UTF-8. */
    default boolean sendToServer(String channel, String text) {
        return sendToServer(channel, text.getBytes(StandardCharsets.UTF_8));
    }

    // ---- feature policies (server side) ----

    /**
     * Tells every Arbor client (now connected and joining later) how this server wants a client-side feature to
     * behave, e.g. {@code setFeaturePolicy("minimap", "off")}. The value travels on Arbor's capability channel;
     * a client mod reads it with {@link Client#serverPolicy}. Policies are advice that Arbor client mods obey: a
     * modified client can ignore them. Keys and values are {@code [a-z0-9_.-]}, 1 to 24 characters; at most 16
     * policies. The values a feature knows are defined by the mod that owns it (the minimap uses {@code off} and
     * {@code surface}). Policies can also be set in {@code config/arbor-policies.properties} in the server folder
     * ({@code minimap=off}); the API overrides the file until restart.
     *
     * @throws IllegalArgumentException for a bad key or value, or more than 16 policies
     * @throws UnsupportedOperationException on a loader older than Arbor 0.7.0
     * @since 0.7.0
     */
    default void setFeaturePolicy(String key, String value) {
        throw new UnsupportedOperationException("Network.setFeaturePolicy needs Arbor 0.7.0 or later");
    }

    /**
     * Removes a policy, so clients see no policy for the key. Does nothing when there was none.
     *
     * @since 0.7.0
     */
    default void clearFeaturePolicy(String key) {
        throw new UnsupportedOperationException("Network.clearFeaturePolicy needs Arbor 0.7.0 or later");
    }
}
