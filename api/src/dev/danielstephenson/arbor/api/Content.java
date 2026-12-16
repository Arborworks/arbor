package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Optional;

/**
 * Virtual content (design A0): things a mod adds without touching the game's registries. Items
 * ({@link #item}) and blocks ({@link #virtualBlock}).
 */
public interface Content {
    /**
     * The key of the {@code minecraft:custom_data} compound on a virtual item's stack; its string
     * value is the item's id, {@code <mod>:<name>}. Fixed: other mods and tools read it.
     */
    String ID_KEY = "arbor_id";

    /**
     * Defines an item. {@code id} is {@code <mod>:<name>} with this mod's own id as the namespace
     * (lowercase letters, digits, {@code _ - . /} in the name). Defining the same id twice replaces
     * the first. Throws IllegalArgumentException for a bad id or a namespace that is not this mod's.
     */
    ItemHandle item(String id, ItemSpec spec);

    /**
     * Registers an item for real: a new entry in the game's item registry, usable by vanilla commands
     * ({@code /give @p <id>}), on the side this mod loads on. Call it from {@link ArborMod#onLoad}
     * only: the registry freezes before the game starts, and a later call throws IllegalStateException.
     * The same id must be registered, in a mod, on the server and on every Arbor client that joins it
     * (the game does not synchronize item registries); a vanilla client cannot hold such an item.
     * {@code spec.standIn()} is the vanilla item the stack is <em>saved as</em> (so a world stays valid
     * without the mod); {@code spec.maxStack()} is the stack size. Same id rules as {@link #item}; a
     * duplicate id throws.
     */
    @Experimental
    ItemHandle registerItem(String id, ItemSpec spec);

    /** The ids of the items registered with {@link #registerItem}, sorted (also their registry order). */
    @Experimental
    List<String> registeredItemIds();

    /**
     * Registers a block for real (EXPERIMENTAL, needs {@code experimental=registries}): a new entry in the
     * game's block registry with one block state appended after every vanilla state, plus a block item with the
     * same id (so {@code /give} and {@code /setblock <pos> <id>} work). {@code onLoad} only, same rules as
     * {@link #registerItem}: the same ids on the server and on every Arbor client; a vanilla client cannot join.
     * <b>Removing the mod later:</b> see {@code docs/registries-phase0.md}, "Phase 0 for blocks": the plain game
     * replaces the unknown block and logs it; read what else is lost before using this.
     */
    @Experimental
    BlockHandle registerBlock(String id, BlockSpec spec);

    /** The ids of the blocks registered with {@link #registerBlock}, sorted. */
    @Experimental
    List<String> registeredBlockIds();

    /**
     * Defines a virtual block (design A0): an ordinary vanilla stand-in block plus an identity record Arbor keeps beside
     * the world. {@code id} is {@code <mod>:<name>} with this mod's id as the namespace, same rules as {@link #item}.
     * Behaviour comes from the handlers on the returned {@link VirtualBlock}. Removing the mod leaves a valid vanilla
     * world with the stand-in blocks. Defining the same id twice replaces the first. Server side only is useful: on a
     * client the handle exists but never fires. Needs Arbor 0.8.0 or later.
     */
    default VirtualBlock virtualBlock(String id, VirtualBlockSpec spec) {
        throw new UnsupportedOperationException("virtual blocks need Arbor 0.8.0 or later");
    }

    /** The virtual block of this mod with that id, if defined. */
    default Optional<VirtualBlock> virtualBlock(String id) {
        throw new UnsupportedOperationException("virtual blocks need Arbor 0.8.0 or later");
    }

    /** The valid record at the location, for any of this mod's virtual blocks. A stale record is dropped by the look. */
    default Optional<VirtualBlockRecord> virtualBlockAt(Location at) {
        throw new UnsupportedOperationException("virtual blocks need Arbor 0.8.0 or later");
    }

    /** A snapshot of every record of this mod (for a mod that builds its own in-memory index at load). */
    default List<VirtualBlockRecord> virtualBlockRecords() {
        throw new UnsupportedOperationException("virtual blocks need Arbor 0.8.0 or later");
    }

    /** A defined item (of any mod), by full id. */
    Optional<ItemHandle> item(String id);

    /** The ids of all defined items, in definition order. */
    List<String> itemIds();

    /**
     * Adds a crafting recipe (A7). {@code id} is {@code <mod>:<name>}, same rules as {@link #item}; adding the same
     * id twice replaces the first. Call it from {@link ArborMod#onLoad}: the recipes go into a data pack of this
     * mod's ({@code arbor/<mod>}) when the server lists its packs at start, and again on {@code /reload}, so a
     * recipe added later only takes effect on the next {@code /reload}. A recipe whose result is an item id nobody
     * defined is left out of the pack with a warning. Throws IllegalArgumentException for a bad id or a shaped
     * pattern character with no key.
     */
    default void recipe(String id, RecipeSpec spec) {
        throw new UnsupportedOperationException("recipes need Arbor 0.6.0 or later");
    }

    /** {@link #recipe} with a shaped spec: {@code key} maps each pattern character to an item id or {@code #tag}. */
    default void shaped(String id, String result, int count, List<String> pattern, java.util.Map<Character, String> key) {
        RecipeSpec spec = RecipeSpec.shaped(result, count, pattern.toArray(String[]::new));
        for (var e : key.entrySet()) {
            spec = spec.key(e.getKey(), e.getValue());
        }
        recipe(id, spec);
    }

    /** {@link #recipe} with a shapeless spec of the given ingredients (item ids or {@code #tags}). */
    default void shapeless(String id, String result, int count, String... ingredients) {
        recipe(id, RecipeSpec.shapeless(result, count, ingredients));
    }

    /** The ids of this mod's recipes, in the order they were added. */
    default List<String> recipeIds() {
        return List.of();
    }
}
