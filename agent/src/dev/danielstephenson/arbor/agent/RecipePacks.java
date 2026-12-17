package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Content;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.RecipeSpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Mod recipes (A7) as one data pack per mod. The {@code packs_discovered} hook runs in
 * {@code PackRepository.discoverAvailable()} (server start and every {@code /reload}) just before the found packs are
 * frozen: each mod with recipes gets its pack folder (re)written under {@code arbor-packs/<mod>/} and a
 * <em>required</em> pack {@code arbor/<mod>} added on top, so the game enables it without a {@code /datapack} step
 * and the plain game loads, crafts and syncs the recipes. 26.3 names (javap): {@code PackLocationInfo(String,
 * Component, PackSource, Optional<KnownPack>)}, {@code PackSelectionConfig(boolean required, Pack$Position, boolean
 * fixedPosition)}, {@code Pack.readMetaAndCreate(info, PathPackResources$PathResourcesSupplier(Path),
 * PackType.SERVER_DATA, config)}; data pack format 121 (the jar's own feature packs).
 */
final class RecipePacks {
    static final String PACK_PREFIX = "arbor/";
    static final int PACK_FORMAT = 121;
    private static final String P = "net.minecraft.";

    /** Mod id -> recipe id -> spec, in the order added. */
    private final Map<String, Map<String, RecipeSpec>> byMod = new ConcurrentHashMap<>();
    private volatile Path root = Path.of("arbor-packs");
    private volatile Function<String, Optional<ItemHandle>> items = id -> Optional.empty();

    /** Where the pack folders go ({@code arbor-packs/} next to the mods folder) and how virtual items are found. */
    void configure(Path root, Function<String, Optional<ItemHandle>> items) {
        this.root = root;
        this.items = items;
    }

    void add(String modId, String id, RecipeSpec spec) {
        byMod.computeIfAbsent(modId, m -> java.util.Collections.synchronizedMap(new LinkedHashMap<>())).put(id, spec);
    }

    List<String> ids(String modId) {
        Map<String, RecipeSpec> r = byMod.get(modId);
        if (r == null) {
            return List.of();
        }
        synchronized (r) {
            return List.copyOf(r.keySet());
        }
    }

    /**
     * The hook: {@code found} is the pack id -> Pack map being built, {@code repository} the PackRepository (for the
     * game's class loader). A failure is logged and leaves that mod's pack out; the game's own packs are untouched.
     */
    @SuppressWarnings("unchecked")
    void discovered(Object found, Object repository) {
        if (!(found instanceof Map<?, ?> map) || repository == null) {
            return;
        }
        for (String modId : new java.util.TreeSet<>(byMod.keySet())) {
            try {
                Predicate<String> known = id -> GameAccess.unchecked("item registry", () -> registryHas(repository, "ITEM", id));
                // The ingredient, remainder and effect checks only drop recipes when they can be made: if the registry
                // cannot be asked on this game version, every id counts as known (today's behaviour).
                boolean[] told = {false};
                Function<String, Predicate<String>> lenient = registry -> id -> {
                    try {
                        return registryHas(repository, registry, id);
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        if (!told[0]) {
                            told[0] = true;
                            ModLoader.log("recipes of " + modId + ": cannot check ids against the " + registry + " registry (" + e + "); not leaving recipes out");
                        }
                        return true;
                    }
                };
                Map<String, String> files = files(modId, known, lenient.apply("ITEM"), lenient.apply("MOB_EFFECT"));
                if (files.isEmpty()) {
                    continue;
                }
                Path dir = root.resolve(modId);
                write(dir, files);
                Object pack = pack(repository, modId, dir);
                if (pack == null) {
                    ModLoader.log("recipes of " + modId + ": the game did not accept the pack in " + dir);
                    continue;
                }
                ((Map<String, Object>) map).put(PACK_PREFIX + modId, pack);
                ModLoader.log("recipes of " + modId + ": " + (files.size() - 1) + " in data pack " + PACK_PREFIX + modId);
            } catch (RuntimeException e) {
                ModLoader.log("recipes of " + modId + " left out: " + e);
            }
        }
    }

    /** pack.mcmeta plus {@code data/<ns>/recipe/<path>.json} per recipe, as relative path -> text. */
    Map<String, String> files(String modId, Predicate<String> vanillaItemExists) {
        return files(modId, vanillaItemExists, id -> true, id -> true);
    }

    /**
     * Like {@link #files(String, Predicate)}, and a recipe is also left out (and logged with the mod, the recipe and the
     * bad id) when an id the game decodes in its file is not there: an ingredient item, the stand-in, the use-remainder
     * item, a consume effect. In 26.3 recipes load as a registry, so one such id would stop the whole server.
     * {@code itemKnown} and {@code effectKnown} answer for game items and mob effects.
     */
    Map<String, String> files(String modId, Predicate<String> vanillaItemExists, Predicate<String> itemKnown,
                              Predicate<String> effectKnown) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, RecipeSpec> recipes = byMod.getOrDefault(modId, Map.of());
        Map<String, RecipeSpec> copy;
        synchronized (recipes) {
            copy = new LinkedHashMap<>(recipes);
        }
        copy.forEach((id, spec) -> {
            Optional<String> result = result(spec, vanillaItemExists);
            if (result.isEmpty()) {
                ModLoader.log("recipe " + id + " left out: result " + spec.result() + " is neither a defined item nor a game item");
                return;
            }
            Optional<String> bad = unknownId(spec, itemKnown, effectKnown);
            if (bad.isPresent()) {
                ModLoader.log("recipe " + id + " of mod " + modId + " left out: " + bad.get());
                return;
            }
            int colon = id.indexOf(':');
            out.put("data/" + id.substring(0, colon) + "/recipe/" + id.substring(colon + 1) + ".json", json(spec, result.get()));
        });
        if (out.isEmpty()) {
            return out;
        }
        Map<String, String> withMeta = new LinkedHashMap<>();
        withMeta.put("pack.mcmeta", "{\"pack\":{\"description\":" + text("Arbor: recipes of " + modId)
                + ",\"min_format\":" + PACK_FORMAT + ",\"max_format\":" + PACK_FORMAT + "}}");
        withMeta.putAll(out);
        return withMeta;
    }

    /**
     * The first id in the recipe's file that the game would refuse, as a log phrase, or empty. Tags ({@code #...}) are
     * not checked: they are not known when the pack is written (data packs define them later) and a tag that no pack
     * defines may stop the load too (see docs/hooks.md, "Recipes"); {@code minecraft:air} is refused by the game's
     * ingredient codec ("Ingredient can't contain air").
     */
    Optional<String> unknownId(RecipeSpec spec, Predicate<String> itemKnown, Predicate<String> effectKnown) {
        List<String> ingredients = spec.shaped()
                ? new java.util.ArrayList<>(new java.util.TreeMap<>(spec.key()).values()) : spec.ingredients();
        for (String i : ingredients) {
            if (!i.startsWith("#") && (i.equals("minecraft:air") || !itemKnown.test(i))) {
                return Optional.of("ingredient " + i + " is not a game item");
            }
        }
        Optional<ItemHandle> virtual = items.apply(spec.result());
        if (virtual.isPresent()) {
            ItemSpec item = virtual.get().spec();
            if (!itemKnown.test(item.standIn())) {
                return Optional.of("stand-in " + item.standIn() + " is not a game item");
            }
            if (item.food() != null) {
                if (item.food().remainder() != null && !itemKnown.test(item.food().remainder())) {
                    return Optional.of("use-remainder " + item.food().remainder() + " is not a game item");
                }
                for (ItemSpec.Effect e : item.food().effects()) {
                    if (!effectKnown.test(e.id())) {
                        return Optional.of("effect " + e.id() + " is not a game effect");
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** The recipe file. */
    static String json(RecipeSpec spec, String resultJson) {
        StringBuilder b = new StringBuilder("{\"type\":\"minecraft:crafting_").append(spec.shaped() ? "shaped" : "shapeless").append('"');
        if (spec.shaped()) {
            b.append(",\"pattern\":[");
            for (int i = 0; i < spec.pattern().size(); i++) {
                b.append(i == 0 ? "" : ",").append(string(spec.pattern().get(i)));
            }
            b.append("],\"key\":{");
            boolean first = true;
            for (var e : new java.util.TreeMap<>(spec.key()).entrySet()) {
                b.append(first ? "" : ",").append(string(String.valueOf(e.getKey()))).append(':').append(string(e.getValue()));
                first = false;
            }
            b.append('}');
        } else {
            b.append(",\"ingredients\":[");
            for (int i = 0; i < spec.ingredients().size(); i++) {
                b.append(i == 0 ? "" : ",").append(string(spec.ingredients().get(i)));
            }
            b.append(']');
        }
        return b.append(",\"result\":").append(resultJson).append('}').toString();
    }

    /**
     * The result stack as recipe JSON: a virtual item is its stand-in with the components {@link ItemAccess#stack}
     * puts on it (same values, decoded by the same codecs, so crafted and given stacks stack together).
     */
    Optional<String> result(RecipeSpec spec, Predicate<String> vanillaItemExists) {
        Optional<ItemHandle> virtual = items.apply(spec.result());
        if (virtual.isEmpty()) {
            return vanillaItemExists.test(spec.result())
                    ? Optional.of("{\"id\":" + string(spec.result()) + ",\"count\":" + spec.count() + "}")
                    : Optional.empty();
        }
        ItemSpec item = virtual.get().spec();
        StringBuilder c = new StringBuilder("{\"minecraft:custom_data\":{").append(string(Content.ID_KEY)).append(':')
                .append(string(virtual.get().id())).append('}');
        if (item.name() != null) {
            c.append(",\"minecraft:item_name\":").append(text(item.name()));
        }
        if (item.customName() != null) {
            c.append(",\"minecraft:custom_name\":").append(text(item.customName()));
        }
        if (item.model() != null) {
            c.append(",\"minecraft:item_model\":").append(string(item.model()));
        }
        if (!item.lore().isEmpty()) {
            c.append(",\"minecraft:lore\":[");
            for (int i = 0; i < item.lore().size(); i++) {
                c.append(i == 0 ? "" : ",").append(text(item.lore().get(i)));
            }
            c.append(']');
        }
        if (item.maxStack() > 0) {
            c.append(",\"minecraft:max_stack_size\":").append(item.maxStack());
        }
        for (String[] f : ItemAccess.foodComponents(item)) {
            c.append(",\"minecraft:").append(f[0].toLowerCase(java.util.Locale.ROOT)).append("\":").append(f[1]);
        }
        return Optional.of("{\"id\":" + string(item.standIn()) + ",\"count\":" + spec.count() + ",\"components\":" + c + "}}");
    }

    /** A literal text component, as {@code Component.literal} gives. */
    static String text(String s) {
        return "{\"text\":" + string(s) + "}";
    }

    /** A JSON string literal. */
    static String string(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        b.append(String.format("\\u%04x", (int) ch));
                    } else {
                        b.append(ch);
                    }
                }
            }
        }
        return b.append('"').toString();
    }

    /** Replaces the folder's contents with {@code files} (a stale recipe from an earlier run must not stay). */
    static void write(Path dir, Map<String, String> files) {
        try {
            if (Files.exists(dir)) {
                try (Stream<Path> walk = Files.walk(dir)) {
                    for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(p);
                    }
                }
            }
            for (var e : files.entrySet()) {
                Path file = dir.resolve(e.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Whether {@code BuiltInRegistries.<field>} ({@code ITEM}, {@code MOB_EFFECT}) has the id. */
    private static boolean registryHas(Object gameObject, String field, String id) throws ReflectiveOperationException {
        Object parsed = Reflect.call(Reflect.gameClass(gameObject, P + "resources.Identifier"), "tryParse", id);
        Object registry = Reflect.gameClass(gameObject, P + "core.registries.BuiltInRegistries").getField(field).get(null);
        return parsed != null && (Boolean) Reflect.call(registry, "containsKey", parsed);
    }

    private static Object pack(Object gameObject, String modId, Path dir) {
        return GameAccess.unchecked("Pack.readMetaAndCreate", () -> {
            String packs = P + "server.packs.";
            Object source = Reflect.gameClass(gameObject, packs + "repository.PackSource").getField("BUILT_IN").get(null);
            Object info = Reflect.create(Reflect.gameClass(gameObject, packs + "PackLocationInfo"), PACK_PREFIX + modId,
                    GameAccess.text(gameObject, "Arbor: " + modId), source, Optional.empty());
            Object top = Reflect.gameClass(gameObject, packs + "repository.Pack$Position").getField("TOP").get(null);
            Object config = Reflect.create(Reflect.gameClass(gameObject, packs + "PackSelectionConfig"), true, top, false);
            Object supplier = Reflect.create(Reflect.gameClass(gameObject, packs + "PathPackResources$PathResourcesSupplier"), dir);
            Object serverData = Reflect.gameClass(gameObject, packs + "PackType").getField("SERVER_DATA").get(null);
            return Reflect.call(Reflect.gameClass(gameObject, packs + "repository.Pack"), "readMetaAndCreate",
                    info, supplier, serverData, config);
        });
    }
}
