package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Objects;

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
 * @param standIn    vanilla item id the stack really is, e.g. {@code minecraft:emerald}
 * @param name       the {@code item_name} component (base name, not italic), or null
 * @param customName the {@code custom_name} component (shown italic like an anvil rename), or null
 * @param model      the {@code item_model} component, a resource-pack item definition id, or null
 * @param lore       the {@code lore} lines (empty for none)
 * @param maxStack   the {@code max_stack_size} component, or 0 to keep the stand-in's
 */
public record ItemSpec(String standIn, String name, String customName, String model, List<String> lore, int maxStack) {
    public ItemSpec {
        Objects.requireNonNull(standIn, "standIn");
        lore = List.copyOf(lore);
        if (maxStack < 0 || maxStack > 99) {
            throw new IllegalArgumentException("maxStack must be 0 (keep) or 1..99: " + maxStack);
        }
    }

    /** A spec backed by the given vanilla item (a namespaced id such as {@code minecraft:stick}). */
    public static ItemSpec stand(String vanillaItemId) {
        return new ItemSpec(vanillaItemId, null, null, null, List.of(), 0);
    }

    public ItemSpec name(String text) {
        return new ItemSpec(standIn, text, customName, model, lore, maxStack);
    }

    public ItemSpec customName(String text) {
        return new ItemSpec(standIn, name, text, model, lore, maxStack);
    }

    public ItemSpec model(String modelId) {
        return new ItemSpec(standIn, name, customName, modelId, lore, maxStack);
    }

    public ItemSpec lore(String... lines) {
        return new ItemSpec(standIn, name, customName, model, List.of(lines), maxStack);
    }

    public ItemSpec maxStack(int n) {
        return new ItemSpec(standIn, name, customName, model, lore, n);
    }
}
