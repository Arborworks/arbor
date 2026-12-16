package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * How a virtual item looks: an immutable description (no game types). A virtual item is an ordinary
 * vanilla item (the stand-in) plus a few components; nothing is added to any game registry, so a
 * vanilla client can hold it and a world that keeps it stays valid without the mod (design A0,
 * docs/design-registries.md).
 *
 * <pre>{@code
 * ItemSpec.stand("minecraft:emerald").name("Ruby").model("my-mod:ruby").lore("Shiny.")
 * }</pre>
 *
 * <p>Food is vanilla components too ({@code food}, {@code consumable}, {@code use_remainder}), so a vanilla
 * client eats it natively, whatever the stand-in is:
 *
 * <pre>{@code
 * ItemSpec.stand("minecraft:paper").name("Berry Pie").food(6, 4.8f).eatSeconds(2)
 *         .useRemainder("minecraft:bowl").consumeEffect("minecraft:speed", 30, 0)
 * }</pre>
 *
 * @param standIn        vanilla item id the stack really is, e.g. {@code minecraft:emerald}
 * @param name           the {@code item_name} component (base name, not italic), or null
 * @param customName     the {@code custom_name} component (shown italic like an anvil rename), or null
 * @param model          the {@code item_model} component, a resource-pack item definition id, or null
 * @param lore           the {@code lore} lines (empty for none)
 * @param maxStack       the {@code max_stack_size} component, or 0 to keep the stand-in's
 * @param food           what eating it does ({@code food} + {@code consumable} + {@code use_remainder}), or null
 * @param profileTexture the {@code profile} component's {@code textures} value (base64, as on a player head), or null
 * @since 0.1.0
 */
public record ItemSpec(String standIn, String name, String customName, String model, List<String> lore, int maxStack,
                       Food food, String profileTexture) {
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/=]{1,32767}");

    public ItemSpec {
        Objects.requireNonNull(standIn, "standIn");
        lore = List.copyOf(lore);
        if (maxStack < 0 || maxStack > 99) {
            throw new IllegalArgumentException("maxStack must be 0 (keep) or 1..99: " + maxStack);
        }
        if (profileTexture != null && !BASE64.matcher(profileTexture).matches()) {
            throw new IllegalArgumentException("profileTexture must be a base64 textures value (as on a player head)");
        }
    }

    /** The spec without food or a profile texture (the shape before Arbor 0.6.0). */
    public ItemSpec(String standIn, String name, String customName, String model, List<String> lore, int maxStack) {
        this(standIn, name, customName, model, lore, maxStack, null, null);
    }

    /** A spec backed by the given vanilla item (a namespaced id such as {@code minecraft:stick}). */
    public static ItemSpec stand(String vanillaItemId) {
        return new ItemSpec(vanillaItemId, null, null, null, List.of(), 0, null, null);
    }

    public ItemSpec name(String text) {
        return new ItemSpec(standIn, text, customName, model, lore, maxStack, food, profileTexture);
    }

    public ItemSpec customName(String text) {
        return new ItemSpec(standIn, name, text, model, lore, maxStack, food, profileTexture);
    }

    public ItemSpec model(String modelId) {
        return new ItemSpec(standIn, name, customName, modelId, lore, maxStack, food, profileTexture);
    }

    public ItemSpec lore(String... lines) {
        return new ItemSpec(standIn, name, customName, model, List.of(lines), maxStack, food, profileTexture);
    }

    public ItemSpec maxStack(int n) {
        return new ItemSpec(standIn, name, customName, model, lore, n, food, profileTexture);
    }

    /**
     * Makes the item edible: it restores {@code nutrition} hunger points (a steak is 8) and {@code saturation}
     * (a steak is 12.8). Eating takes 1.6 s unless {@link #eatSeconds} says otherwise; only when hungry
     * unless {@link #alwaysEdible}.
     */
    public ItemSpec food(int nutrition, float saturation) {
        return withFood(new Food(nutrition, saturation, false, Food.DEFAULT_SECONDS, false, null, List.of()));
    }

    /** Edible even with a full hunger bar (like a golden apple). Needs {@link #food} first. */
    public ItemSpec alwaysEdible() {
        Food f = food("alwaysEdible");
        return withFood(new Food(f.nutrition(), f.saturation(), true, f.seconds(), f.drink(), f.remainder(), f.effects()));
    }

    /** How long eating takes, in seconds (vanilla food: 1.6, dried kelp: 0.8). Needs {@link #food} first. */
    public ItemSpec eatSeconds(float seconds) {
        Food f = food("eatSeconds");
        return withFood(new Food(f.nutrition(), f.saturation(), f.alwaysEdible(), seconds, f.drink(), f.remainder(), f.effects()));
    }

    /** Drunk rather than eaten (the potion animation and sound). Needs {@link #food} first. */
    public ItemSpec drink() {
        Food f = food("drink");
        return withFood(new Food(f.nutrition(), f.saturation(), f.alwaysEdible(), f.seconds(), true, f.remainder(), f.effects()));
    }

    /** The vanilla item left behind once it is eaten, e.g. {@code minecraft:bowl}. Needs {@link #food} first. */
    public ItemSpec useRemainder(String vanillaItemId) {
        Food f = food("useRemainder");
        return withFood(new Food(f.nutrition(), f.saturation(), f.alwaysEdible(), f.seconds(), f.drink(), vanillaItemId, f.effects()));
    }

    /** Eating it gives the effect (e.g. {@code minecraft:speed}) for {@code seconds}; amplifier 0 is level I. */
    public ItemSpec consumeEffect(String effectId, int seconds, int amplifier) {
        return consumeEffect(effectId, seconds, amplifier, 1f);
    }

    /** Like {@link #consumeEffect(String, int, int)}, with the given chance (0 to 1). Needs {@link #food} first. */
    public ItemSpec consumeEffect(String effectId, int seconds, int amplifier, float chance) {
        Food f = food("consumeEffect");
        List<Effect> effects = new ArrayList<>(f.effects());
        effects.add(new Effect(effectId, seconds, amplifier, chance));
        return withFood(new Food(f.nutrition(), f.saturation(), f.alwaysEdible(), f.seconds(), f.drink(), f.remainder(), effects));
    }

    /**
     * The skin a head model shows: the {@code textures} property value of a player profile (base64 of
     * {@code {"textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/..."}}}}). Pair it with
     * {@code model("minecraft:player_head")} to give any item a head look; the client downloads the skin.
     */
    public ItemSpec profileTexture(String base64) {
        return new ItemSpec(standIn, name, customName, model, lore, maxStack, food, base64);
    }

    private Food food(String method) {
        if (food == null) {
            throw new IllegalStateException(method + " needs food(nutrition, saturation) first");
        }
        return food;
    }

    private ItemSpec withFood(Food f) {
        return new ItemSpec(standIn, name, customName, model, lore, maxStack, f, profileTexture);
    }

    /**
     * What eating the item does.
     *
     * @param nutrition    hunger points restored (0 or more)
     * @param saturation   saturation restored (0 or more)
     * @param alwaysEdible edible with a full hunger bar
     * @param seconds      how long eating takes (more than 0)
     * @param drink        drunk (potion animation and sound) rather than eaten
     * @param remainder    the vanilla item left behind, or null
     * @param effects      effects given when eaten
     */
    public record Food(int nutrition, float saturation, boolean alwaysEdible, float seconds, boolean drink,
                       String remainder, List<Effect> effects) {
        /** The game's own eating time. */
        public static final float DEFAULT_SECONDS = 1.6f;

        public Food {
            if (nutrition < 0 || !(saturation >= 0) || !Float.isFinite(saturation) || !(seconds > 0) || seconds > 3600) {
                throw new IllegalArgumentException("food needs nutrition >= 0, a finite saturation >= 0 and 0 < seconds <= 3600: "
                        + nutrition + ", " + saturation + ", " + seconds);
            }
            if (remainder != null && !ID.matcher(remainder).matches()) {
                throw new IllegalArgumentException("useRemainder must be an item id such as minecraft:bowl: " + remainder);
            }
            effects = List.copyOf(effects);
        }
    }

    /**
     * An effect given when the item is eaten.
     *
     * @param id        effect id, e.g. {@code minecraft:speed}
     * @param seconds   duration (1 or more)
     * @param amplifier 0 for level I, up to 255
     * @param chance    probability, 0 to 1
     */
    public record Effect(String id, int seconds, int amplifier, float chance) {
        public Effect {
            if (id == null || !ID.matcher(id).matches()) {
                throw new IllegalArgumentException("effect must be an id such as minecraft:speed: " + id);
            }
            if (seconds < 1 || seconds > 1_000_000 || amplifier < 0 || amplifier > 255 || !(chance >= 0 && chance <= 1)) {
                throw new IllegalArgumentException("effect " + id + " needs seconds >= 1, amplifier 0..255, chance 0..1");
            }
        }
    }
}
