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
            return stack;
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
