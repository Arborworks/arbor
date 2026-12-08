package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Items a mod registers for real (design A1, docs/design-registries.md). Mods declare them in
 * {@code onLoad}, which runs before any game class loads; the agent adds them to {@code
 * BuiltInRegistries.ITEM} in the one window before the game freezes its registries (the
 * {@code registries_open} hook, {@code BuiltInRegistries.freeze()} entry), on both sides, in sorted id
 * order, so the numeric ids (appended after every vanilla id) agree between a server and a client that
 * carry the same mods. 26.3 names: see {@code docs/registries-phase0.md}, "Phase 2".
 */
final class RegisteredItems {
    private static final String P = "net.minecraft.";

    /** id -> definition, sorted by id (that order is the registration order, hence the id order). */
    private final Map<String, ItemSpec> pending = new TreeMap<>();
    private final Map<String, ItemHandle> handles = new TreeMap<>();
    private final Map<String, Object> items = new TreeMap<>();
    private volatile boolean open;
    private volatile boolean done;

    synchronized void add(String id, ItemSpec spec, ItemHandle handle) {
        if (done) {
            throw new IllegalStateException("registries are frozen: register items in onLoad, not later (" + id + ")");
        }
        if (pending.putIfAbsent(id, spec) != null) {
            throw new IllegalArgumentException("item " + id + " is already registered");
        }
        handles.put(id, handle);
    }

    synchronized List<String> ids() {
        return new ArrayList<>(pending.keySet());
    }

    synchronized ItemSpec spec(String id) {
        return pending.get(id);
    }

    /** Called from the {@code registries_open} hook, once; the argument is the BuiltInRegistries class. */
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
            Class<?> properties = Class.forName(P + "world.item.Item$Properties", false, game);
            Class<?> itemClass = Class.forName(P + "world.item.Item", false, game);
            Object itemRegistry = builtInRegistries.getField("ITEM").get(null);
            Object itemsKey = Class.forName(P + "core.registries.Registries", false, game).getField("ITEM").get(null);
            for (Map.Entry<String, ItemSpec> e : pending.entrySet()) {
                Object id = Reflect.call(identifier, "tryParse", e.getKey());
                Object key = Reflect.call(resourceKey, "create", itemsKey, id);
                Object props = Reflect.create(properties);
                props = Reflect.call(props, "setId", key);
                if (e.getValue().maxStack() > 0) {
                    props = Reflect.call(props, "stacksTo", e.getValue().maxStack());
                }
                Object item = Reflect.create(itemClass, props);
                Reflect.call(registryClass, "register", itemRegistry, key, item);
                items.put(e.getKey(), item);
                ModLoader.log("registered item " + e.getKey() + " (id "
                        + Reflect.call(itemRegistry, "getId", item) + ")");
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Fail open: no mod item, the game still starts; give() reports it.
            items.clear();
            ModLoader.log("could not register items (" + e + "); the game runs without them");
        } finally {
            done = true;
        }
    }

    /**
     * Hook {@code client_language}: gives each registered item with a name the translation of its
     * description id ({@code item.<namespace>.<path>}, what {@code Item} builds from its registry key),
     * so a client shows "Hello gem" instead of the raw key. {@code language} is the new {@code ClientLanguage}.
     */
    void patchLanguage(Object language, java.util.function.Consumer<Map<String, String>> more) {
        try {
            java.lang.reflect.Field storage = language.getClass().getDeclaredField("storage");
            storage.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> merged = new java.util.HashMap<>((Map<String, String>) storage.get(language));
            for (Map.Entry<String, ItemSpec> e : pending.entrySet()) {
                String name = e.getValue().name() != null ? e.getValue().name() : e.getValue().customName();
                if (name != null) {
                    String id = e.getKey();
                    merged.putIfAbsent("item." + id.replace(':', '.').replace('/', '.'), name);
                }
            }
            more.accept(merged);
            storage.set(language, merged);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not add item names to the language (the client shows raw keys): " + e);
        }
    }

    /** The registered {@code Item} object, or null (not registered, or the game refused it). */
    Object item(String id) {
        return items.get(id);
    }

    boolean give(String id, Player player, int count) {
        Object item = items.get(id);
        if (item == null || player == null || count < 1) {
            return false;
        }
        Object handle = player.handle();
        ItemAccess.give(handle, GameAccess.unchecked("registered item stack", () -> Reflect.create(
                Reflect.gameClass(handle, P + "world.item.ItemStack"), item, count)));
        return true;
    }
}
