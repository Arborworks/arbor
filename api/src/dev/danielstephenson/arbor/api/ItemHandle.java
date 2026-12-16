package dev.danielstephenson.arbor.api;

/**
 * A virtual item a mod defined with {@link Content#item}.
 *
 * @since 0.1.0
 */
public interface ItemHandle {
    /** The full id, {@code <mod>:<name>}. */
    String id();

    /** What the item looks like. */
    ItemSpec spec();

    /**
     * Puts {@code count} of the item in the player's inventory (what does not fit is dropped at their
     * feet). The stack is a plain stand-in item whose {@code custom_data} holds {@link Content#ID_KEY}
     * = the id. Server thread only. Returns false (and logs) if the game refused, e.g. the stand-in
     * is not a vanilla item.
     */
    boolean give(Player player, int count);

    /**
     * Whether the stack is this item: not empty and its {@code arbor_id} ({@link ItemView#arborId()}) equals
     * {@link #id()}. Plain stacks of the stand-in item never match.
     *
     * @since 0.8.0
     */
    default boolean matches(ItemView stack) {
        return stack != null && !stack.isEmpty() && stack.arborId().filter(id()::equals).isPresent();
    }

    /**
     * Drops {@code count} of the item as an item entity at the location (a stack of the stand-in with the same
     * components {@link #give} uses), with the game's usual small random toss. Empty if the dimension is unknown
     * or the game refused. Server thread only. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default java.util.Optional<EntityHandle> drop(Location at, int count) {
        throw new UnsupportedOperationException("dropping items needs Arbor 0.8.0 or later");
    }
}
