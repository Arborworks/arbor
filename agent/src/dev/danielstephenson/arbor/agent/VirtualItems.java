package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Content;
import dev.danielstephenson.arbor.api.BlockHandle;
import dev.danielstephenson.arbor.api.BlockSpec;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.RecipeSpec;
import dev.danielstephenson.arbor.api.VirtualBlock;
import dev.danielstephenson.arbor.api.VirtualBlockRecord;
import dev.danielstephenson.arbor.api.VirtualBlockSpec;
import dev.danielstephenson.arbor.api.Location;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/** One mod's view of virtual content ({@link Content}); the definitions live in a shared {@link Registry}. */
final class VirtualItems implements Content {
    private static final Pattern STAND_IN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_./-]{1,64}");

    /** Every mod's virtual items, so mods can look each other's up by id. */
    static final class Registry {
        private final Map<String, ItemHandle> byId = new ConcurrentHashMap<>();
        private final List<String> order = new CopyOnWriteArrayList<>();

        ItemHandle byId(String id) {
            return id == null ? null : byId.get(id);
        }
    }

    private final String modId;
    private final Registry registry;
    private final ModLogger log;
    private final RegisteredItems registered;
    private final boolean registriesAllowed;
    private final RegisteredBlocks registeredBlocks;
    private final RecipePacks recipes;
    private VirtualBlocks blocks;

    /** The descriptor opt-in ({@code experimental=registries}) that registerItem needs. */
    static final String EXPERIMENTAL_REGISTRIES = "registries";

    VirtualItems(String modId, Registry registry, ModLogger log) {
        this(modId, registry, log, new RegisteredItems(), false);
    }

    VirtualItems(String modId, Registry registry, ModLogger log, RegisteredItems registered, boolean registriesAllowed) {
        this(modId, registry, log, registered, new RegisteredBlocks(), registriesAllowed);
    }

    VirtualItems(String modId, Registry registry, ModLogger log, RegisteredItems registered,
                 RegisteredBlocks registeredBlocks, boolean registriesAllowed) {
        this(modId, registry, log, registered, registeredBlocks, new RecipePacks(), registriesAllowed);
    }

    VirtualItems(String modId, Registry registry, ModLogger log, RegisteredItems registered,
                 RegisteredBlocks registeredBlocks, RecipePacks recipes, boolean registriesAllowed) {
        this.recipes = recipes;
        this.registeredBlocks = registeredBlocks;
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

    /** A registered item is saved as its stand-in, so the stand-in is required and must look like a vanilla item id. */
    private static void checkStandIn(String id, ItemSpec spec) {
        String stand = spec.standIn();
        if (stand == null || !STAND_IN.matcher(stand).matches() || !stand.startsWith("minecraft:")) {
            throw new IllegalArgumentException("registered item " + id + " needs standIn = a vanilla item id such as"
                    + " minecraft:amethyst_shard (it is what the item is saved as): " + stand);
        }
    }

    /** Attaches this mod's virtual blocks (the loader does it right after construction). */
    VirtualItems blocks(VirtualBlocks blocks) {
        this.blocks = blocks;
        return this;
    }

    private VirtualBlocks blocks() {
        if (blocks == null) {
            throw new UnsupportedOperationException("virtual blocks are not available here");
        }
        return blocks;
    }

    @Override
    public VirtualBlock virtualBlock(String id, VirtualBlockSpec spec) {
        return blocks().define(id, spec);
    }

    @Override
    public Optional<VirtualBlock> virtualBlock(String id) {
        return blocks().byId(id);
    }

    @Override
    public Optional<VirtualBlockRecord> virtualBlockAt(Location at) {
        return blocks().recordAt(at);
    }

    @Override
    public List<VirtualBlockRecord> virtualBlockRecords() {
        return blocks().records();
    }

    @Override
    public ItemHandle registerItem(String id, ItemSpec spec) {
        checkId(id, spec);
        checkStandIn(id, spec);
        if (!registriesAllowed) {
            throw new IllegalStateException("registerItem is experimental: add experimental=" + EXPERIMENTAL_REGISTRIES
                    + " to " + ModDescriptor.FILE + " (and read docs/hooks.md, \"Registered items\")");
        }
        log.warn("EXPERIMENTAL registered item " + id + ": saved as its stand-in " + spec.standIn() + " (the plain game"
                + " then shows the stand-in, nothing is lost; not yet proven for every kind of save, see"
                + " docs/hooks.md \"Lossless registered items\"). Players need the mod too (virtual items do not)");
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
    public BlockHandle registerBlock(String id, BlockSpec spec) {
        int colon = id == null ? -1 : id.indexOf(':');
        if (colon < 0 || !id.substring(0, colon).equals(modId) || !NAME.matcher(id.substring(colon + 1)).matches()) {
            throw new IllegalArgumentException("block id must be \"" + modId + ":<name>\" (lowercase a-z 0-9 _ - . /): " + id);
        }
        if (spec == null) {
            throw new IllegalArgumentException("block spec is null");
        }
        if (!registriesAllowed) {
            throw new IllegalStateException("registerBlock is experimental: add experimental=" + EXPERIMENTAL_REGISTRIES
                    + " to " + ModDescriptor.FILE + " (and read docs/hooks.md, \"Registered blocks\": removing the mod later"
                    + " replaces these blocks in worlds)");
        }
        log.warn("EXPERIMENTAL registered block " + id + ": if mod " + modId + " is removed later, the plain game"
                + " cannot read " + id + " and replaces it (see docs/registries-phase0.md, \"Phase 0 for blocks\")");
        BlockHandle handle = new BlockHandle() {
            @Override public String id() { return id; }
            @Override public BlockSpec spec() { return spec; }
            @Override public String toString() { return id; }
        };
        registeredBlocks.add(id, spec, handle);
        return handle;
    }

    @Override
    public List<String> registeredBlockIds() {
        return registeredBlocks.ids();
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
            @Override public Optional<dev.danielstephenson.arbor.api.EntityHandle> drop(dev.danielstephenson.arbor.api.Location at, int count) {
                Object server = WorldAccess.server;
                if (server == null || at == null || count < 1 || count > 64) {
                    return Optional.empty();
                }
                try {
                    Object stack = ItemAccess.stack(server, spec, id, count);
                    return Optional.ofNullable(WorldAccess.dropStack(server, at, stack)).map(Facades::entityHandle);
                } catch (IllegalStateException | IllegalArgumentException e) {
                    log.warn("could not drop " + id + ": " + e.getMessage());
                    return Optional.empty();
                }
            }
            @Override public String toString() { return id; }
        };
        if (registry.byId.put(id, handle) == null) {
            registry.order.add(id);
        }
        return handle;
    }

    @Override
    public void recipe(String id, RecipeSpec spec) {
        int colon = id == null ? -1 : id.indexOf(':');
        if (colon < 0 || !id.substring(0, colon).equals(modId) || !NAME.matcher(id.substring(colon + 1)).matches()) {
            throw new IllegalArgumentException("recipe id must be \"" + modId + ":<name>\" (lowercase a-z 0-9 _ - . /): " + id);
        }
        if (spec == null) {
            throw new IllegalArgumentException("recipe spec is null");
        }
        recipes.add(modId, id, spec.checked());
    }

    @Override
    public List<String> recipeIds() {
        return recipes.ids(modId);
    }

    @Override
    public Optional<ItemHandle> item(String id) {
        return Optional.ofNullable(registry.byId.get(id));
    }

    @Override
    public List<String> itemIds() {
        return new ArrayList<>(registry.order);
    }

    /** The most one give may hand out (about 1500 stacks): more is a mistake, and refused before anything is given. */
    static final int MAX_GIVE = 100_000;

    /** {@code count} split into stacks of at most 64 (the last one smaller), in order. */
    static int[] pieces(int count) {
        int n = (count + 63) / 64;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = Math.min(64, count - i * 64);
        }
        return out;
    }

    /**
     * Hands over each stack in order and returns how many went through. When the first one fails nothing was given, so the
     * failure is thrown and the caller reports false. A later failure is not thrown: a caller that hears "false" refunds
     * the whole price, and the player would keep the stacks already given (free coins).
     */
    static int giveAll(List<Object> stacks, java.util.function.Consumer<Object> give) {
        int given = 0;
        for (Object stack : stacks) {
            try {
                give.accept(stack);
            } catch (IllegalStateException | IllegalArgumentException e) {
                if (given == 0) {
                    throw e;
                }
                return given;
            }
            given++;
        }
        return given;
    }

    private boolean giveTo(ItemHandle item, Player player, int count) {
        if (player == null || count < 1 || count > MAX_GIVE) {
            return false;
        }
        try {
            Object handle = player.handle();
            // Never one stack above 64: what does not fit the inventory is dropped as ONE item entity, and the game
            // cannot save a stack above 99 (the item count codec is 1..99), so a big drop would vanish at the next save.
            // Every stack is built before any is handed over, so a bad item fails with nothing given.
            List<Object> stacks = new ArrayList<>();
            for (int piece : pieces(count)) {
                stacks.add(ItemAccess.stack(handle, item.spec(), item.id(), piece));
            }
            int given = giveAll(stacks, stack -> ItemAccess.give(handle, stack));
            if (given < stacks.size()) {
                log.warn("gave only " + given + " of " + stacks.size() + " stacks of " + item.id() + " to " + player.name()
                        + " (" + count + " in all); the rest must be given by hand");
                return true;
            }
            log.info("gave " + count + " x " + item.id() + " (stand-in " + item.spec().standIn() + ") to " + player.name());
            return true;
        } catch (IllegalStateException | IllegalArgumentException e) {
            log.warn("could not give " + item.id() + " to " + player.name() + ": " + e.getMessage());
            return false;
        }
    }
}
