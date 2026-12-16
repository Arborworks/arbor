package dev.danielstephenson.arbor.api;

/**
 * Floating text a vanilla client shows at a place in the world. Made of packets only: Arbor sends each player in
 * range a text display entity that exists nowhere on the server, so nothing is added to the level or saved.
 * Methods that change the hologram take effect for everyone who sees it, and may be called on the server thread
 * only. Setters return the hologram, so calls can be chained. After {@link #remove()} every other method but
 * {@link #removed()} throws {@link IllegalStateException}.
 *
 * @since 0.8.0
 */
public interface Hologram {
    /** The text now shown. */
    Text text();

    /** Replaces the text; a {@code \n} in it starts a new line. At most 1000 characters. */
    Hologram setText(Text text);

    /** Plain-string form of {@link #setText(Text)}. */
    default Hologram setText(String text) {
        return setText(Text.literal(text));
    }

    /** Where the hologram is (its centre; the text is drawn around this point). */
    Location location();

    /** Moves it, to any dimension of the server. Throws IllegalArgumentException for a bad number or unknown dimension. */
    Hologram moveTo(Location to);

    /**
     * How the text turns toward the viewer: {@code "center"} (the default, always faces the viewer), {@code "vertical"}
     * (turns left and right only), {@code "horizontal"} or {@code "fixed"} (uses the yaw and pitch of the location).
     * Throws IllegalArgumentException for any other word.
     */
    Hologram billboard(String mode);

    /**
     * The background colour as 0xAARRGGBB; 0 is a fully transparent background (none). Without a call the game's
     * own translucent dark background is used.
     */
    Hologram background(int argb);

    /** Size of the text, 1 is the game's normal size; above 0, at most 16. */
    Hologram scale(float scale);

    /** Whether the text casts a drop shadow (off by default). */
    Hologram shadow(boolean on);

    /** Takes it away from every player and forgets it. Does nothing the second time. */
    void remove();

    /** True once {@link #remove} was called or the hologram was removed when the server stopped or its mod failed to load. */
    boolean removed();
}
