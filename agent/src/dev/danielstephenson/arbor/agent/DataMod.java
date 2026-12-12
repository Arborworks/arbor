package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModDependency;
import dev.danielstephenson.arbor.api.ModInfo;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * A data mod: a folder or jar with an {@code arbor-mod.json} (format: docs/data-mods.md) and no code. {@link #parse}
 * checks the whole file and either returns the mod or throws {@link Invalid} listing the mistakes as
 * {@code file: $.json.path: what is wrong}; {@link #mod()} is the {@link ArborMod} that adds the content through the
 * ordinary API when it loads, so a data mod is a normal mod to everything else.
 */
final class DataMod {
    static final String FILE = "arbor-mod.json";

    /** The mistakes found in one file (at most {@value #MAX_ERRORS} are listed). */
    static final class Invalid extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        Invalid(String message) {
            super(message);
        }
    }

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_./-]{1,64}");
    private static final Pattern CMD = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern GAME_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Set<String> RULE_EVENTS = Set.of("player-join", "block-break");
    private static final int MAX_ERRORS = 8;

    /** A give action: {@code item} is this mod's item name ({@code ruby}) or a game id ({@code minecraft:apple}). */
    record Give(String item, int count) {}

    record Command(String name, int permission, List<String> aliases, String reply, Give give) {}

    record Rule(String name, String on, String block, String dimension, boolean cancel, String message, Give give) {}

    final ModInfo info;
    final Map<String, ItemSpec> items;
    final Map<String, RecipeSpec> recipes;
    final List<Command> commands;
    final List<Rule> rules;

    private DataMod(ModInfo info, Map<String, ItemSpec> items, Map<String, RecipeSpec> recipes, List<Command> commands, List<Rule> rules) {
        this.info = info;
        this.items = items;
        this.recipes = recipes;
        this.commands = commands;
        this.rules = rules;
    }

    /** The mod id in {@code text} without validating the rest (to name a mod whose file is otherwise bad); null if none. */
    static String peekId(String text) {
        try {
            return Json.parse(text) instanceof Map<?, ?> m && m.get("id") instanceof String s && ID.matcher(s).matches() ? s : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Parses and validates {@code text}; {@code source} (a file or jar name) starts the error message. */
    @SuppressWarnings("unchecked")
    static DataMod parse(String source, String text) {
        Object root;
        try {
            root = Json.parse(text);
        } catch (IllegalArgumentException e) {
            throw new Invalid(source + ": " + e.getMessage());
        }
        if (!(root instanceof Map<?, ?>)) {
            throw new Invalid(source + ": $: the file must be a JSON object");
        }
        List<String> errors = new ArrayList<>();
        Obj o = new Obj((Map<String, Object>) root, "$", errors);
        String id = o.string("id", true);
        if (id != null && !ID.matcher(id).matches()) {
            o.error("id", "must be 1 to 64 of a-z 0-9 _ - : " + id);
            id = null;
        }
        String version = o.string("version", false);
        if (version != null && !Versions.valid(version)) {
            o.error("version", "must be dotted numbers like 1.2.0: " + version);
            version = null;
        }
        String requires = o.string("requires-arbor", false);
        if (requires != null && !Versions.valid(requires)) {
            o.error("requires-arbor", "must be dotted numbers like 0.6.0: " + requires);
            requires = null;
        }
        String name = o.string("name", false);
        String description = o.string("description", false);
        List<String> authors = o.strings("authors");
        List<ModDependency> depends = deps(o, "depends");
        List<ModDependency> optional = deps(o, "optional-depends");

        Map<String, ItemSpec> items = new LinkedHashMap<>();
        Obj itemsObj = o.object("items");
        for (String key : itemsObj.keys()) {
            if (!NAME.matcher(key).matches()) {
                itemsObj.error(key, "an item name is 1 to 64 of a-z 0-9 _ . / - : " + key);
            }
            ItemSpec spec = item(itemsObj.object(key));
            if (spec != null) {
                items.put(key, spec);
            }
        }
        Map<String, RecipeSpec> recipes = new LinkedHashMap<>();
        Obj recipesObj = o.object("recipes");
        for (String key : recipesObj.keys()) {
            if (!NAME.matcher(key).matches()) {
                recipesObj.error(key, "a recipe name is 1 to 64 of a-z 0-9 _ . / - : " + key);
            }
            RecipeSpec spec = recipe(recipesObj.object(key), id, itemsObj);
            if (spec != null) {
                recipes.put(key, spec);
            }
        }
        List<Command> commands = new ArrayList<>();
        Obj commandsObj = o.object("commands");
        for (String key : commandsObj.keys()) {
            Command c = command(commandsObj.object(key), key, itemsObj);
            if (c != null) {
                commands.add(c);
            }
        }
        List<Rule> rules = new ArrayList<>();
        List<Obj> ruleObjs = o.objects("rules");
        for (int n = 0; n < ruleObjs.size(); n++) {
            Rule r = rule(ruleObjs.get(n), n, itemsObj);
            if (r != null) {
                rules.add(r);
            }
        }
        o.done();
        if (!errors.isEmpty()) {
            List<String> shown = errors.subList(0, Math.min(errors.size(), MAX_ERRORS));
            String more = errors.size() > MAX_ERRORS ? "; and " + (errors.size() - MAX_ERRORS) + " more" : "";
            throw new Invalid(source + ": " + String.join("; ", shown) + more);
        }
        ModInfo info = new ModInfo(id, version == null ? "unknown" : version, name == null ? id : name,
                description == null ? "" : description, authors, requires, depends, optional);
        return new DataMod(info, items, recipes, commands, rules);
    }

    // ---- sections ----

    private static List<ModDependency> deps(Obj o, String key) {
        List<ModDependency> out = new ArrayList<>();
        List<String> raw = o.strings(key);
        for (int n = 0; n < raw.size(); n++) {
            String s = raw.get(n);
            int at = s.indexOf(">=");
            String depId = (at < 0 ? s : s.substring(0, at)).trim();
            String min = at < 0 ? null : s.substring(at + 2).trim();
            if (!ID.matcher(depId).matches() || (min != null && !Versions.valid(min))) {
                o.error(key + "[" + n + "]", "use a mod id or id>=version: " + s);
            } else {
                out.add(new ModDependency(depId, min));
            }
        }
        return List.copyOf(out);
    }

    private static ItemSpec item(Obj o) {
        int before = o.errors.size();
        String stand = o.string("stand-in", true);
        ItemSpec spec = null;
        if (stand != null) {
            if (!GAME_ID.matcher(stand).matches()) {
                o.error("stand-in", "must be a game item id like minecraft:emerald: " + stand);
            } else {
                spec = ItemSpec.stand(stand);
            }
        }
        String name = o.string("name", false);
        String custom = o.string("custom-name", false);
        String model = o.string("model", false);
        List<String> lore = o.strings("lore");
        Integer maxStack = o.integer("max-stack", 1, 99, false);
        String texture = o.string("profile-texture", false);
        Obj food = o.object("food");
        Integer nutrition = null;
        Double saturation = null;
        boolean always = false;
        boolean drink = false;
        Double seconds = null;
        String remainder = null;
        List<ItemSpec.Effect> effects = new ArrayList<>();
        if (food.present()) {
            nutrition = food.integer("nutrition", 0, 1000, true);
            saturation = food.number("saturation", 0, 1000, true);
            always = food.bool("always-edible");
            drink = food.bool("drink");
            seconds = food.number("eat-seconds", 0.05, 3600, false);
            remainder = food.string("remainder", false);
            for (Obj e : food.objects("effects")) {
                ItemSpec.Effect fx = effect(e);
                if (fx != null) {
                    effects.add(fx);
                }
            }
            food.done();
        }
        o.done();
        if (o.errors.size() != before || spec == null) {
            return null;
        }
        try {
            spec = spec.name(name).customName(custom).model(model).lore(lore.toArray(String[]::new));
            if (maxStack != null) {
                spec = spec.maxStack(maxStack);
            }
            if (texture != null) {
                spec = spec.profileTexture(texture);
            }
        } catch (IllegalArgumentException e) {
            o.error("", e.getMessage());
            return null;
        }
        if (food.present()) {
            try {
                spec = spec.food(nutrition, saturation.floatValue());
                if (always) {
                    spec = spec.alwaysEdible();
                }
                if (drink) {
                    spec = spec.drink();
                }
                if (seconds != null) {
                    spec = spec.eatSeconds(seconds.floatValue());
                }
                if (remainder != null) {
                    spec = spec.useRemainder(remainder);
                }
                for (ItemSpec.Effect fx : effects) {
                    spec = spec.consumeEffect(fx.id(), fx.seconds(), fx.amplifier(), fx.chance());
                }
            } catch (IllegalArgumentException e) {
                food.error("", e.getMessage());
                return null;
            }
        }
        return spec;
    }

    private static ItemSpec.Effect effect(Obj e) {
        String id = e.string("id", true);
        Integer seconds = e.integer("seconds", 1, 1_000_000, true);
        Integer amp = e.integer("amplifier", 0, 255, false);
        Double chance = e.number("chance", 0, 1, false);
        e.done();
        if (id == null || seconds == null) {
            return null;
        }
        try {
            return new ItemSpec.Effect(id, seconds, amp == null ? 0 : amp, chance == null ? 1f : chance.floatValue());
        } catch (IllegalArgumentException ex) {
            e.error("", ex.getMessage());
            return null;
        }
    }

    private static RecipeSpec recipe(Obj o, String modId, Obj itemsObj) {
        int before = o.errors.size();
        String result = o.string("result", true);
        Integer count = o.integer("count", 1, 99, false);
        boolean shaped = o.has("pattern");
        List<String> pattern = o.strings("pattern");
        Obj key = o.object("key");
        boolean shapeless = o.has("ingredients");
        List<String> ingredients = o.strings("ingredients");
        if (shaped == shapeless) {
            o.error("", "give exactly one of \"pattern\" (shaped, with \"key\") or \"ingredients\" (shapeless)");
        }
        String full = null;
        if (result != null) {
            if (result.contains(":")) {
                full = result;
            } else if (itemsObj.has(result)) {
                full = modId + ":" + result;
            } else {
                o.error("result", "no item named \"" + result + "\" in this mod's \"items\" (write minecraft:... for a game item)");
            }
        }
        Map<Character, String> keys = new LinkedHashMap<>();
        for (String k : key.keys()) {
            String v = key.string(k, true);
            if (k.length() != 1) {
                key.error(k, "a key is one character");
            } else if (v != null) {
                if (!v.contains(":")) {
                    key.error(k, "an ingredient is a game item id or #tag like minecraft:emerald (a mod's own item cannot be an ingredient): " + v);
                } else {
                    keys.put(k.charAt(0), v);
                }
            }
        }
        for (int n = 0; n < ingredients.size(); n++) {
            if (!ingredients.get(n).contains(":")) {
                o.error("ingredients[" + n + "]", "an ingredient is a game item id or #tag like minecraft:emerald: " + ingredients.get(n));
            }
        }
        o.done();
        if (o.errors.size() != before || full == null) {
            return null;
        }
        try {
            int n = count == null ? 1 : count;
            return shaped ? new RecipeSpec(true, full, n, pattern, keys, List.of()).checked()
                    : new RecipeSpec(false, full, n, List.of(), Map.of(), ingredients);
        } catch (IllegalArgumentException e) {
            o.error("", e.getMessage());
            return null;
        }
    }

    private static Give give(Obj o, String key, Obj itemsObj) {
        if (!o.has(key)) {
            return null;
        }
        Obj g = o.object(key);
        String item = g.string("item", true);
        Integer count = g.integer("count", 1, 64, false);
        g.done();
        if (item == null) {
            return null;
        }
        if (item.contains(":") ? !GAME_ID.matcher(item).matches() : !itemsObj.has(item)) {
            g.error("item", "no item named \"" + item + "\" in this mod's \"items\" (write minecraft:... for a game item)");
            return null;
        }
        return new Give(item, count == null ? 1 : count);
    }

    private static Command command(Obj o, String name, Obj itemsObj) {
        int before = o.errors.size();
        if (!CMD.matcher(name).matches()) {
            o.error("", "a command name is 1 to 32 of a-z 0-9 _ - : " + name);
        }
        Integer perm = o.integer("permission", 0, 4, false);
        List<String> aliases = o.strings("aliases");
        for (String a : aliases) {
            if (!CMD.matcher(a).matches()) {
                o.error("aliases", "an alias is 1 to 32 of a-z 0-9 _ - : " + a);
            }
        }
        String reply = o.string("reply", false);
        Give give = give(o, "give", itemsObj);
        if (reply == null && give == null && o.errors.size() == before) {
            o.error("", "a command needs a \"reply\" or a \"give\"");
        }
        o.done();
        return o.errors.size() == before ? new Command(name, perm == null ? 0 : perm, aliases, reply, give) : null;
    }

    private static Rule rule(Obj o, int n, Obj itemsObj) {
        int before = o.errors.size();
        String name = o.string("name", false);
        String on = o.string("on", true);
        if (on != null && !RULE_EVENTS.contains(on)) {
            o.error("on", "must be one of " + new TreeSet<>(RULE_EVENTS) + ": " + on);
            on = null;
        }
        String block = o.string("block", false);
        String dimension = o.string("dimension", false);
        boolean cancel = o.bool("cancel");
        String message = o.string("message", false);
        Give give = give(o, "give", itemsObj);
        if (on != null && !on.equals("block-break") && (block != null || dimension != null || cancel)) {
            o.error("", "\"block\", \"dimension\" and \"cancel\" are only for \"on\": \"block-break\"");
        }
        if (block != null && !GAME_ID.matcher(block).matches()) {
            o.error("block", "must be a block id like minecraft:dirt: " + block);
        }
        if (dimension != null && !GAME_ID.matcher(dimension).matches()) {
            o.error("dimension", "must be a dimension id like minecraft:overworld: " + dimension);
        }
        if (on != null && !cancel && message == null && give == null && o.errors.size() == before) {
            o.error("", "a rule needs at least one of \"cancel\", \"message\" or \"give\"");
        }
        o.done();
        return o.errors.size() == before ? new Rule(name == null ? "rule-" + n : name, on, block, dimension, cancel, message, give) : null;
    }

    // ---- the mod ----

    /** The {@link ArborMod} that adds this data mod's content when it loads. */
    ArborMod mod() {
        return new ArborMod() {
            @Override public String id() { return info.id(); }
            @Override public String name() { return info.name(); }
            @Override public String version() { return info.version().equals("unknown") ? "" : info.version(); }
            @Override public void onLoad(ModContext ctx) { load(ctx); }
        };
    }

    private void load(ModContext ctx) {
        String ns = info.id();
        Map<String, ItemHandle> handles = new LinkedHashMap<>();
        for (var e : items.entrySet()) {
            handles.put(e.getKey(), ctx.content().item(ns + ":" + e.getKey(), e.getValue()));
        }
        for (var e : recipes.entrySet()) {
            ctx.content().recipe(ns + ":" + e.getKey(), e.getValue());
        }
        for (Command c : commands) {
            var b = ctx.commands().command(c.name()).permission(c.permission());
            if (!c.aliases().isEmpty()) {
                b = b.alias(c.aliases().toArray(String[]::new));
            }
            b.executes(sender -> {
                ctx.logger().info("command /" + c.name() + " run by " + sender.name());
                if (c.give() != null) {
                    Player p = sender.player().orElse(null);
                    if (p == null) {
                        sender.reply("Only a player can use /" + c.name());
                        return;
                    }
                    give(ctx, handles, c.give(), p);
                }
                if (c.reply() != null) {
                    sender.reply(c.reply().replace("{player}", sender.name()));
                }
            });
        }
        for (Rule r : rules) {
            switch (r.on()) {
                case "player-join" -> ctx.events().onPlayerJoin(p -> fire(ctx, handles, r, p));
                case "block-break" -> ctx.events().onBeforeBlockBreak(e -> {
                    if (r.dimension() != null && !r.dimension().equals(e.dimension())) {
                        return;
                    }
                    if (r.block() != null) {
                        var pos = e.pos();
                        var at = ctx.server().blockAt(new Location(e.dimension(), pos.x(), pos.y(), pos.z(), 0f, 0f));
                        if (at.isEmpty() || !at.get().equals(r.block())) {
                            return;
                        }
                    }
                    if (r.cancel()) {
                        e.cancel();
                    }
                    fire(ctx, handles, r, e.player());
                });
                default -> throw new IllegalStateException("unknown event " + r.on());
            }
        }
        ctx.logger().info("data mod: " + items.size() + " item(s), " + recipes.size() + " recipe(s), "
                + commands.size() + " command(s), " + rules.size() + " rule(s)");
    }

    private static void fire(ModContext ctx, Map<String, ItemHandle> handles, Rule r, Player p) {
        ctx.logger().info("rule " + r.name() + " (" + r.on() + ") fired for " + p.name() + (r.cancel() ? ", cancelled" : ""));
        if (r.message() != null) {
            p.sendMessage(r.message().replace("{player}", p.name()));
        }
        if (r.give() != null) {
            give(ctx, handles, r.give(), p);
        }
    }

    private static void give(ModContext ctx, Map<String, ItemHandle> handles, Give g, Player p) {
        try {
            ItemHandle h = handles.get(g.item());
            if (h != null) {
                h.give(p, g.count());
            } else {
                p.give(g.item(), g.count());
            }
        } catch (RuntimeException e) {
            ctx.logger().warn("could not give " + g.item() + " to " + p.name() + ": " + e.getMessage());
        }
    }

    // ---- reading a JSON object with paths ----

    /** A JSON object being read: typed getters note mistakes (with their path) instead of throwing. */
    private static final class Obj {
        final Map<String, Object> map;
        final String path;
        final List<String> errors;
        private final Set<String> used = new LinkedHashSet<>();

        Obj(Map<String, Object> map, String path, List<String> errors) {
            this.map = map;
            this.path = path;
            this.errors = errors;
        }

        boolean present() { return !map.isEmpty(); }

        boolean has(String key) { return map.containsKey(key); }

        Set<String> keys() {
            used.addAll(map.keySet());
            return new LinkedHashSet<>(map.keySet());
        }

        void error(String key, String what) {
            errors.add((key.isEmpty() ? path : path + "." + key) + ": " + what);
        }

        private Object take(String key) {
            used.add(key);
            return map.get(key);
        }

        String string(String key, boolean required) {
            Object v = take(key);
            if (v instanceof String s) {
                return s;
            }
            if (v != null || map.containsKey(key)) {
                error(key, "must be a string");
            } else if (required) {
                error(key, "required");
            }
            return null;
        }

        List<String> strings(String key) {
            Object v = take(key);
            List<String> out = new ArrayList<>();
            if (v == null) {
                if (map.containsKey(key)) {
                    error(key, "must be a list of strings");
                }
            } else if (!(v instanceof List<?> l)) {
                error(key, "must be a list of strings");
            } else {
                for (int n = 0; n < l.size(); n++) {
                    if (l.get(n) instanceof String s) {
                        out.add(s);
                    } else {
                        error(key + "[" + n + "]", "must be a string");
                    }
                }
            }
            return out;
        }

        boolean bool(String key) {
            Object v = take(key);
            if (v instanceof Boolean b) {
                return b;
            }
            if (v != null || map.containsKey(key)) {
                error(key, "must be true or false");
            }
            return false;
        }

        Integer integer(String key, int min, int max, boolean required) {
            Object v = take(key);
            if (v == null && !map.containsKey(key)) {
                if (required) {
                    error(key, "required");
                }
                return null;
            }
            if (!(v instanceof Long n) || n < min || n > max) {
                error(key, "must be a whole number from " + min + " to " + max + ": " + v);
                return null;
            }
            return n.intValue();
        }

        Double number(String key, double min, double max, boolean required) {
            Object v = take(key);
            if (v == null && !map.containsKey(key)) {
                if (required) {
                    error(key, "required");
                }
                return null;
            }
            if (!(v instanceof Number n) || !(n.doubleValue() >= min && n.doubleValue() <= max)) {
                error(key, "must be a number from " + min + " to " + max + ": " + v);
                return null;
            }
            return n.doubleValue();
        }

        /** The object under {@code key}; an empty one (not {@link #present}) when absent or not an object. */
        @SuppressWarnings("unchecked")
        Obj object(String key) {
            Object v = take(key);
            String sub = path + "." + key;
            if (v instanceof Map<?, ?> m) {
                return new Obj((Map<String, Object>) m, sub, errors);
            }
            if (v != null || map.containsKey(key)) {
                error(key, "must be an object");
            }
            return new Obj(new LinkedHashMap<>(), sub, errors);
        }

        @SuppressWarnings("unchecked")
        List<Obj> objects(String key) {
            Object v = take(key);
            List<Obj> out = new ArrayList<>();
            if (v == null) {
                if (map.containsKey(key)) {
                    error(key, "must be a list of objects");
                }
            } else if (!(v instanceof List<?> l)) {
                error(key, "must be a list of objects");
            } else {
                for (int n = 0; n < l.size(); n++) {
                    if (l.get(n) instanceof Map<?, ?> m) {
                        out.add(new Obj((Map<String, Object>) m, path + "." + key + "[" + n + "]", errors));
                    } else {
                        error(key + "[" + n + "]", "must be an object");
                    }
                }
            }
            return out;
        }

        /** Notes every key never read: a typo is an error, not silently ignored. */
        void done() {
            for (String k : map.keySet()) {
                if (!used.contains(k)) {
                    error(k, "unknown key");
                }
            }
        }
    }
}
