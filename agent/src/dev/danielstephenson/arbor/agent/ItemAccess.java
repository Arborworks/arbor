package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Content;
import dev.danielstephenson.arbor.api.ItemSpec;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds and hands out virtual item stacks, by reflection. 26.3 names (javap on the server jar,
 * docs/registries-phase0.md): {@code BuiltInRegistries.ITEM} (a DefaultedRegistry: an unknown key
 * gives air, so {@code containsKey} is checked first), {@code Identifier.parse},
 * {@code Registry.containsKey(Identifier)/getValue(Identifier)}, {@code ItemStack(ItemLike, int)},
 * {@code ItemStack.set(DataComponentType, Object)}, {@code DataComponents.CUSTOM_DATA / ITEM_NAME /
 * CUSTOM_NAME / ITEM_MODEL / LORE / MAX_STACK_SIZE}, {@code CustomData.of(CompoundTag)},
 * {@code CompoundTag.putString}, {@code ItemLore(List)}, {@code Component.literal},
 * {@code Player.getInventory}, {@code Inventory.placeItemBackInInventory(ItemStack, Prediction)},
 * {@code Prediction.SERVER_ONLY}.
 */
final class ItemAccess {
    private static final String P = "net.minecraft.";

    private ItemAccess() {}

    /** A plain stack of a registered item (minecraft:barrier when the id is unknown), for UI icons. */
    static Object vanillaStack(Object gameObject, String itemId, int count) {
        return GameAccess.unchecked("vanilla item stack", () -> {
            Class<?> identifier = Reflect.gameClass(gameObject, P + "resources.Identifier");
            Object registry = Reflect.gameClass(gameObject, P + "core.registries.BuiltInRegistries").getField("ITEM").get(null);
            Object id = Reflect.call(identifier, "tryParse", itemId);
            if (id == null || !(Boolean) Reflect.call(registry, "containsKey", id)) {
                id = Reflect.call(identifier, "tryParse", "minecraft:barrier");
            }
            return Reflect.create(Reflect.gameClass(gameObject, P + "world.item.ItemStack"), Reflect.call(registry, "getValue", id), count);
        });
    }

    /** Builds a stack of {@code count} items: the stand-in plus the spec's components and the identity key. */
    static Object stack(Object gameObject, ItemSpec spec, String arborId, int count) {
        return GameAccess.unchecked("virtual item stack", () -> {
            Class<?> identifier = Reflect.gameClass(gameObject, P + "resources.Identifier");
            Object standId = Reflect.call(identifier, "tryParse", spec.standIn());
            Object registry = Reflect.gameClass(gameObject, P + "core.registries.BuiltInRegistries").getField("ITEM").get(null);
            if (standId == null || !(Boolean) Reflect.call(registry, "containsKey", standId)) {
                throw new IllegalArgumentException("stand-in " + spec.standIn() + " is not a vanilla item");
            }
            Object item = Reflect.call(registry, "getValue", standId);
            Object stack = Reflect.create(Reflect.gameClass(gameObject, P + "world.item.ItemStack"), item, count);
            Class<?> components = Reflect.gameClass(gameObject, P + "core.component.DataComponents");
            // identity: custom_data {arbor_id: "<mod>:<name>"}
            Object tag = Reflect.create(Reflect.gameClass(gameObject, P + "nbt.CompoundTag"));
            Reflect.call(tag, "putString", Content.ID_KEY, arborId);
            Reflect.call(stack, "set", components.getField("CUSTOM_DATA").get(null),
                    Reflect.call(Reflect.gameClass(gameObject, P + "world.item.component.CustomData"), "of", tag));
            if (spec.name() != null) {
                Reflect.call(stack, "set", components.getField("ITEM_NAME").get(null), GameAccess.text(gameObject, spec.name()));
            }
            if (spec.customName() != null) {
                Reflect.call(stack, "set", components.getField("CUSTOM_NAME").get(null), GameAccess.text(gameObject, spec.customName()));
            }
            if (spec.model() != null) {
                Object model = Reflect.call(identifier, "tryParse", spec.model());
                if (model == null) {
                    throw new IllegalArgumentException("model " + spec.model() + " is not a valid id");
                }
                Reflect.call(stack, "set", components.getField("ITEM_MODEL").get(null), model);
            }
            if (!spec.lore().isEmpty()) {
                List<Object> lines = new ArrayList<>();
                for (String line : spec.lore()) {
                    lines.add(GameAccess.text(gameObject, line));
                }
                Reflect.call(stack, "set", components.getField("LORE").get(null),
                        Reflect.create(Reflect.gameClass(gameObject, P + "world.item.component.ItemLore"), lines));
            }
            if (spec.maxStack() > 0) {
                Reflect.call(stack, "set", components.getField("MAX_STACK_SIZE").get(null), spec.maxStack());
            }
            for (String[] c : foodComponents(spec)) {
                Object type = components.getField(c[0]).get(null);
                Reflect.call(stack, "set", type, parse(gameObject, type, c[1]));
            }
            return stack;
        });
    }

    /**
     * The food and profile components of a spec, as {@code {DataComponents field, JSON}} pairs. They are decoded
     * with the game's own codecs ({@link #parse}), so the stack carries exactly what a data pack would give it.
     * Every id and the texture were checked by the spec's constructors, so no value needs escaping.
     */
    static List<String[]> foodComponents(ItemSpec spec) {
        List<String[]> out = new ArrayList<>();
        ItemSpec.Food food = spec.food();
        if (food != null) {
            out.add(new String[] {"FOOD", "{\"nutrition\":" + food.nutrition() + ",\"saturation\":" + food.saturation()
                    + ",\"can_always_eat\":" + food.alwaysEdible() + "}"});
            StringBuilder consumable = new StringBuilder("{\"consume_seconds\":").append(food.seconds())
                    .append(",\"animation\":\"").append(food.drink() ? "drink" : "eat").append('"');
            if (food.drink()) {
                consumable.append(",\"sound\":\"minecraft:entity.generic.drink\",\"has_consume_particles\":false");
            }
            if (!food.effects().isEmpty()) {
                consumable.append(",\"on_consume_effects\":[");
                for (int i = 0; i < food.effects().size(); i++) {
                    ItemSpec.Effect e = food.effects().get(i);
                    consumable.append(i == 0 ? "" : ",").append("{\"type\":\"minecraft:apply_effects\",\"effects\":[{\"id\":\"")
                            .append(e.id()).append("\",\"duration\":").append(e.seconds() * 20L).append(",\"amplifier\":")
                            .append(e.amplifier()).append("}],\"probability\":").append(e.chance()).append('}');
                }
                consumable.append(']');
            }
            out.add(new String[] {"CONSUMABLE", consumable.append('}').toString()});
            if (food.remainder() != null) {
                out.add(new String[] {"USE_REMAINDER", "{\"id\":\"" + food.remainder() + "\"}"});
            }
        }
        if (spec.profileTexture() != null) {
            out.add(new String[] {"PROFILE", "{\"properties\":[{\"name\":\"textures\",\"value\":\"" + spec.profileTexture() + "\"}]}"});
        }
        return out;
    }

    /** {@code type.codec().parse(RegistryOps over JsonOps, json).getOrThrow()}; a bad value says which component. */
    private static Object parse(Object gameObject, Object type, String json) throws ReflectiveOperationException {
        Object level = Reflect.call(gameObject, "level");
        Object jsonOps = Reflect.gameClass(gameObject, "com.mojang.serialization.JsonOps").getField("INSTANCE").get(null);
        Object ops = Reflect.call(Reflect.call(level, "registryAccess"), "createSerializationContext", jsonOps);
        Object element = Reflect.call(Reflect.gameClass(gameObject, "com.google.gson.JsonParser"), "parseString", json);
        Object result = Reflect.call(Reflect.call(type, "codec"), "parse", ops, element);
        Object error = Reflect.call(result, "error");
        if ((Boolean) Reflect.call(error, "isPresent")) {
            throw new IllegalArgumentException("component " + type + " " + json + ": "
                    + Reflect.call(Reflect.call(error, "get"), "message"));
        }
        return Reflect.call(Reflect.call(result, "result"), "get");
    }

    /** Drops {@code count} of the item as item entities at the player (one per full stack), not via the inventory. */
    static void drop(Object serverPlayer, dev.danielstephenson.arbor.api.ItemSpec spec, String arborId, int count) {
        GameAccess.unchecked("drop item", () -> {
            Object level = Reflect.call(serverPlayer, "level");
            int remaining = count;
            while (remaining > 0) {
                Object stack = stack(serverPlayer, spec, arborId, 1);
                int chunk = Math.min(remaining, (Integer) Reflect.call(stack, "getMaxStackSize"));
                Reflect.call(stack, "setCount", chunk);
                remaining -= chunk;
                Object entity = Reflect.call(serverPlayer, "spawnAtLocation", level, stack);
                // The player's own drop (Q) waits 40 ticks before it can be picked up; without a delay the
                // dropping player stands in the stacks and collects them again the next tick.
                if (entity != null) {
                    Reflect.call(entity, "setPickUpDelay", 40);
                }
            }
            return null;
        });
    }

    /** Puts the stack in the player's inventory; what does not fit is dropped (the game's own method). */
    static void give(Object serverPlayer, Object stack) {
        GameAccess.unchecked("Inventory.placeItemBackInInventory", () -> {
            Object inventory = Reflect.call(serverPlayer, "getInventory");
            Class<?> prediction = Reflect.gameClass(serverPlayer, P + "util.Prediction");
            return Reflect.call(inventory, "placeItemBackInInventory", stack, prediction.getField("SERVER_ONLY").get(null));
        });
    }
}
