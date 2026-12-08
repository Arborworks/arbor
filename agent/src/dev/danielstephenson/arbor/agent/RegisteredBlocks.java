package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BlockHandle;
import dev.danielstephenson.arbor.api.BlockSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Blocks a mod registers for real (EXPERIMENTAL; design A1, docs/registries-phase0.md "Phase 0 for blocks").
 * Same window as {@link RegisteredItems} (the {@code registries_open} hook), run right after it: each block is
 * added to {@code BuiltInRegistries.BLOCK}, its block states are appended to {@code Block.BLOCK_STATE_REGISTRY}
 * (the game fills that id map once, at the end of the {@code Blocks} static initializer, so the agent repeats
 * that step for its own blocks, in sorted id order, so server and client assign the same state ids), and a
 * {@code BlockItem} with the same id is registered.
 */
final class RegisteredBlocks {
    private static final String P = "net.minecraft.";

    private final Map<String, BlockSpec> pending = new TreeMap<>();
    private final Map<String, BlockHandle> handles = new TreeMap<>();
    private volatile boolean open;
    private volatile boolean done;

    synchronized void add(String id, BlockSpec spec, BlockHandle handle) {
        if (done) {
            throw new IllegalStateException("registries are frozen: register blocks in onLoad, not later (" + id + ")");
        }
        if (pending.putIfAbsent(id, spec) != null) {
            throw new IllegalArgumentException("block " + id + " is already registered");
        }
        handles.put(id, handle);
    }

    synchronized List<String> ids() {
        return new ArrayList<>(pending.keySet());
    }

    /** Called from the {@code registries_open} hook after the items; the argument is the BuiltInRegistries class. */
    synchronized void open(Class<?> builtInRegistries) {
        if (open) {
            return;
        }
        open = true;
        if (pending.isEmpty()) {
            return;
        }
        try {
            ClassLoader game = builtInRegistries.getClassLoader();
            Class<?> identifier = Class.forName(P + "resources.Identifier", false, game);
            Class<?> resourceKey = Class.forName(P + "resources.ResourceKey", false, game);
            Class<?> registryClass = Class.forName(P + "core.Registry", false, game);
            Class<?> registries = Class.forName(P + "core.registries.Registries", false, game);
            Class<?> blockClass = Class.forName(P + "world.level.block.Block", false, game);
            Class<?> blockProps = Class.forName(P + "world.level.block.state.BlockBehaviour$Properties", false, game);
            Class<?> itemClass = Class.forName(P + "world.item.Item", false, game);
            Class<?> itemProps = Class.forName(P + "world.item.Item$Properties", false, game);
            Class<?> blockItemClass = Class.forName(P + "world.item.BlockItem", false, game);
            Object blockRegistry = builtInRegistries.getField("BLOCK").get(null);
            Object itemRegistry = builtInRegistries.getField("ITEM").get(null);
            Object blocksKey = registries.getField("BLOCK").get(null);
            Object itemsKey = registries.getField("ITEM").get(null);
            Object stateIds = blockClass.getField("BLOCK_STATE_REGISTRY").get(null);
            Map<Object, Object> byBlock = castMap(itemClass.getField("BY_BLOCK").get(null));
            for (Map.Entry<String, BlockSpec> e : pending.entrySet()) {
                Object id = Reflect.call(identifier, "tryParse", e.getKey());
                Object key = Reflect.call(resourceKey, "create", blocksKey, id);
                Object props = Reflect.call(blockProps, "of");
                props = Reflect.call(props, "setId", key);
                props = Reflect.call(props, "strength", e.getValue().hardness(), e.getValue().resistance());
                Object block = Reflect.create(blockClass, props);
                Reflect.call(registryClass, "register", blockRegistry, key, block);
                // the Blocks initializer's last step, for our block: an id per state, then the state's cache
                Object stateDefinition = Reflect.call(block, "getStateDefinition");
                int first = -1;
                int count = 0;
                for (Object state : (Iterable<?>) Reflect.call(stateDefinition, "getPossibleStates")) {
                    Reflect.call(stateIds, "add", state);
                    Reflect.call(state, "initCache");
                    if (first < 0) {
                        first = (Integer) Reflect.call(blockClass, "getId", state);
                    }
                    count++;
                }
                // the block item, same id
                Object itemKey = Reflect.call(resourceKey, "create", itemsKey, id);
                Object ip = Reflect.create(itemProps);
                ip = Reflect.call(ip, "setId", itemKey);
                ip = Reflect.call(ip, "useBlockDescriptionPrefix");
                Object blockItem = Reflect.create(blockItemClass, block, ip);
                Reflect.call(blockItem, "registerBlocks", byBlock, blockItem);
                Reflect.call(registryClass, "register", itemRegistry, itemKey, blockItem);
                ModLoader.log("registered block " + e.getKey() + " (" + count + " state(s) from state id " + first
                        + ", block item id " + Reflect.call(itemRegistry, "getId", blockItem) + ")");
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not register blocks (" + e + "); the game runs without them");
        } finally {
            done = true;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> castMap(Object o) {
        return (Map<Object, Object>) o;
    }

    /** Hook {@code client_language}: names for the block item and the block ({@code block.<ns>.<path>}). */
    void patchLanguage(Map<String, String> merged) {
        for (Map.Entry<String, BlockSpec> e : pending.entrySet()) {
            if (e.getValue().name() != null) {
                merged.putIfAbsent("block." + e.getKey().replace(':', '.').replace('/', '.'), e.getValue().name());
            }
        }
    }
}
