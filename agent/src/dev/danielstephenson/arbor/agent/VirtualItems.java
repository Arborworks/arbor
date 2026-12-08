package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Content;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/** One mod's view of virtual content ({@link Content}); the definitions live in a shared {@link Registry}. */
final class VirtualItems implements Content {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_./-]{1,64}");

    /** Every mod's virtual items, so mods can look each other's up by id. */
    static final class Registry {
        private final Map<String, ItemHandle> byId = new ConcurrentHashMap<>();
        private final List<String> order = new CopyOnWriteArrayList<>();
    }

    private final String modId;
    private final Registry registry;
    private final ModLogger log;
    private final RegisteredItems registered;
    private final boolean registriesAllowed;

    /** The descriptor opt-in ({@code experimental=registries}) that registerItem needs. */
    static final String EXPERIMENTAL_REGISTRIES = "registries";

    VirtualItems(String modId, Registry registry, ModLogger log) {
        this(modId, registry, log, new RegisteredItems(), false);
    }

    VirtualItems(String modId, Registry registry, ModLogger log, RegisteredItems registered, boolean registriesAllowed) {
        this.modId = modId;
        this.registry = registry;
        this.log = log;
        this.registered = registered;
        this.registriesAllowed = registriesAllowed;
    }

    private void checkId(String id, ItemSpec spec) {
        int colon = id == null ? -1 : id.indexOf(':');
        if (colon < 0 || !id.substring(0, colon).equals(modId) || !NAME.matcher(id.substring(colon + 1)).matches()) {
            throw new IllegalArgumentException("item id must be \"" + modId + ":<name>\" (lowercase a-z 0-9 _ - . /): " + id);
        }
        if (spec == null) {
            throw new IllegalArgumentException("item spec is null");
        }
    }

    @Override
    public ItemHandle registerItem(String id, ItemSpec spec) {
        checkId(id, spec);
        if (!registriesAllowed) {
            throw new IllegalStateException("registerItem is experimental: add experimental=" + EXPERIMENTAL_REGISTRIES
                    + " to " + ModDescriptor.FILE + " (and read docs/hooks.md, \"Registered items\": removing the mod later"
                    + " deletes these items from worlds)");
        }
        log.warn("EXPERIMENTAL registered item " + id + ": if mod " + modId + " is removed later, the plain game"
                + " DELETES every " + id + " from the world on its next save (virtual items do not have this problem)");
        ItemHandle handle = new ItemHandle() {
            @Override public String id() { return id; }
            @Override public ItemSpec spec() { return spec; }
            @Override public boolean give(Player player, int count) {
                try {
                    boolean ok = registered.give(id, player, count);
                    if (ok) {
                        log.info("gave " + count + " x " + id + " (registered item) to " + player.name());
                    } else {
                        log.warn("could not give registered item " + id + " (not registered in this game run)");
                    }
                    return ok;
                } catch (IllegalStateException | IllegalArgumentException e) {
                    log.warn("could not give " + id + ": " + e.getMessage());
                    return false;
                }
            }
            @Override public String toString() { return id; }
        };
        registered.add(id, spec, handle);
        return handle;
    }

    @Override
    public List<String> registeredItemIds() {
        return registered.ids();
    }

    @Override
    public ItemHandle item(String id, ItemSpec spec) {
        int colon = id == null ? -1 : id.indexOf(':');
        if (colon < 0 || !id.substring(0, colon).equals(modId) || !NAME.matcher(id.substring(colon + 1)).matches()) {
            throw new IllegalArgumentException("item id must be \"" + modId + ":<name>\" (lowercase a-z 0-9 _ - . /): " + id);
        }
        if (spec == null) {
            throw new IllegalArgumentException("item spec is null");
        }
        ItemHandle handle = new ItemHandle() {
            @Override public String id() { return id; }
            @Override public ItemSpec spec() { return spec; }
            @Override public boolean give(Player player, int count) { return giveTo(this, player, count); }
            @Override public String toString() { return id; }
        };
        if (registry.byId.put(id, handle) == null) {
            registry.order.add(id);
        }
        return handle;
    }

    @Override
    public Optional<ItemHandle> item(String id) {
        return Optional.ofNullable(registry.byId.get(id));
    }

    @Override
    public List<String> itemIds() {
        return new ArrayList<>(registry.order);
    }

    private boolean giveTo(ItemHandle item, Player player, int count) {
        if (player == null || count < 1) {
            return false;
        }
        try {
            Object handle = player.handle();
            ItemAccess.give(handle, ItemAccess.stack(handle, item.spec(), item.id(), count));
            log.info("gave " + count + " x " + item.id() + " (stand-in " + item.spec().standIn() + ") to " + player.name());
            return true;
        } catch (IllegalStateException | IllegalArgumentException e) {
            log.warn("could not give " + item.id() + " to " + player.name() + ": " + e.getMessage());
            return false;
        }
    }
}
