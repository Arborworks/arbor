package dev.danielstephenson.arbor.api;

/**
 * The game just placed the stand-in of a virtual block from the block's item. A handler turns that into the final
 * state (a facing from the player's look, say) or refuses.
 *
 * @since 0.8.0
 */
public interface VirtualBlockPlace {
    VirtualBlock block();

    Player player();

    String dimension();

    BlockPos pos();

    /** The state the game placed (a vanilla state string). */
    String state();

    /** The player's yaw when they placed it, in degrees. */
    float yaw();
}
