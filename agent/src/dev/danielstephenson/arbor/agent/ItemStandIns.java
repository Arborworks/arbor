package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ItemSpec;
import java.util.function.Function;

/**
 * Lossless saving of registered items: a stack of a registered item is <b>written</b> as its stand-in
 * (a vanilla item) with the identity in {@code custom_data}, and a stand-in carrying that identity is
 * <b>read</b> as the registered item again. So a world saved with the mod loads on the plain game with
 * stand-ins instead of losing the items, and loads back as registered items with the mod.
 *
 * <p>Where: the {@code ItemStack} and {@code ItemStackTemplate} record codecs (everything the game saves
 * goes through them: inventories, ender chests, block entities, nested container contents, item entities,
 * item frames, equipment). Their "id" and "components" field getters are wrapped ({@code WRAP_INDY}
 * hooks) and the constructors they call get rewritten arguments ({@code REWRITE_ARGS}). Nothing else
 * (the network codecs, ordinary {@code new ItemStack}) is touched. The stand-in only exists in serialized
 * form. Names: docs/hooks.md, "Lossless registered items".
 *
 * <p>What is written for a registered stack {@code S} (item R, patch P = its components relative to R's
 * defaults): the stand-in item, the count, and patch P plus {@code custom_data.arbor_reg = "<id>"} (merged into
 * S's own custom_data), plus {@code item_name} (the spec's display name) and {@code max_stack_size} (R's
 * value) unless P already sets them. Reading reverses exactly that: P is applied to R's defaults after
 * dropping the added identity key (and the added name / stack size when they still equal what was added).
 */
final class ItemStandIns {
    /** The key in {@code custom_data} that carries the registered item's id. */
    static final String KEY = "arbor_reg";

    private final RegisteredItems registered;

    ItemStandIns(RegisteredItems registered) {
        this.registered = registered;
    }

    /** {@code ITEM_CODEC_HOLDER}: the codec's "id" getter, wrapped. */
    Function<Object, Object> wrapHolder(Function<Object, Object> original) {
        return x -> {
            Object holder = original.apply(x);
            Object stand = registered.standInHolderFor(holder);
            return stand != null ? stand : holder;
        };
    }

    /** {@code ITEM_CODEC_PATCH}: the codec's "components" getter, wrapped. */
    Function<Object, Object> wrapPatch(Function<Object, Object> original) {
        return x -> {
            Object patch = original.apply(x);
            if (!registered.hasItems()) {
                return patch;
            }
            try {
                String id = registered.idOfHolder(Reflect.call(x, "typeHolder"));
                return id == null ? patch : encode(id, patch);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // Never lose the stack because of a bug here: the id getter already chose the stand-in, so
                // a failure would write a plain stand-in. Say so loudly; this should be impossible.
                ModLoader.log("STAND-IN SAVE FAILED for a registered stack (" + e + "): it is saved as a bare stand-in");
                return patch;
            }
        };
    }

    /** {@code ITEM_CODEC_DECODE}: {@code args = {Holder, DataComponentPatch}} of the constructor; changed in place. */
    void decode(Object[] args) {
        if (!registered.hasItems() || !registered.isStandInHolder(args[0])) {
            return;
        }
        try {
            Object[] result = decode(args[0], args[1]);
            if (result != null) {
                args[0] = result[0];
                args[1] = result[1];
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not turn a stand-in back into its registered item (left as the stand-in): " + e);
        }
    }

    private Object encode(String id, Object patch) throws ReflectiveOperationException {
        ItemSpec spec = registered.spec(id);
        Object item = registered.item(id);
        Class<?> components = Reflect.gameClass(item, P + "core.component.DataComponents");
        Class<?> patchClass = Reflect.gameClass(item, P + "core.component.DataComponentPatch");
        Object customData = components.getField("CUSTOM_DATA").get(null);
        Object itemName = components.getField("ITEM_NAME").get(null);
        Object maxStack = components.getField("MAX_STACK_SIZE").get(null);
        Object split = Reflect.call(patch, "split");
        Object added = Reflect.call(split, "added");
        Object removed = Reflect.call(split, "removed");
        Object builder = Reflect.call(patchClass, "builder");
        for (Object typed : (Iterable<?>) added) {
            Reflect.call(builder, "set", typed);
        }
        for (Object type : (Iterable<?>) removed) {
            Reflect.call(builder, "remove", type);
        }
        // identity, merged into the stack's own custom_data
        Object existing = Reflect.call(added, "get", customData);
        Class<?> tagClass = Reflect.gameClass(item, P + "nbt.CompoundTag");
        Object tag = existing == null ? Reflect.create(tagClass) : Reflect.call(existing, "copyTag");
        Reflect.call(tag, "putString", KEY, id);
        Reflect.call(builder, "set", customData,
                Reflect.call(Reflect.gameClass(item, P + "world.item.component.CustomData"), "of", tag));
        boolean nameTouched = Reflect.call(added, "get", itemName) != null || containsType(removed, itemName);
        String display = displayName(spec);
        if (display != null && !nameTouched) {
            Reflect.call(builder, "set", itemName, GameAccess.text(item, display));
        }
        boolean sizeTouched = Reflect.call(added, "get", maxStack) != null || containsType(removed, maxStack);
        if (!sizeTouched) {
            // a stand-in with a smaller stack size (ender pearl: 16) must still hold the registered stack's count
            Object size = defaultMaxStack(item, maxStack);
            if (size != null) {
                Reflect.call(builder, "set", maxStack, size);
            }
        }
        return Reflect.call(builder, "build");
    }

    private Object[] decode(Object holder, Object patch) throws ReflectiveOperationException {
        Object standItem = Reflect.call(holder, "value");
        Object split = Reflect.call(patch, "split");
        Object added = Reflect.call(split, "added");
        Class<?> components = Reflect.gameClass(standItem, P + "core.component.DataComponents");
        Object customData = components.getField("CUSTOM_DATA").get(null);
        Object data = Reflect.call(added, "get", customData);
        if (data == null) {
            return null;
        }
        Object tag = Reflect.call(data, "copyTag");
        String id = (String) Reflect.call(tag, "getStringOr", KEY, "");
        Object regItem = registered.item(id);
        if (id.isEmpty() || regItem == null || !registered.standsInFor(id, holder)) {
            return null; // not ours, or the mod no longer has that item: it stays a stand-in
        }
        ItemSpec spec = registered.spec(id);
        Object itemName = components.getField("ITEM_NAME").get(null);
        Object maxStack = components.getField("MAX_STACK_SIZE").get(null);
        Object removed = Reflect.call(split, "removed");
        Object builder = Reflect.call(Reflect.gameClass(standItem, P + "core.component.DataComponentPatch"), "builder");
        String display = displayName(spec);
        Object addedName = display == null ? null : GameAccess.text(standItem, display);
        Object defaultSize = defaultMaxStack(regItem, maxStack);
        for (Object typed : (Iterable<?>) added) {
            Object type = Reflect.call(typed, "type");
            Object value = Reflect.call(typed, "value");
            if (type == customData) {
                continue; // rebuilt below, without the identity
            }
            if (type == itemName && value.equals(addedName)) {
                continue; // what the save added: back to the registered item's own name
            }
            if (type == maxStack && value.equals(defaultSize)) {
                continue;
            }
            Reflect.call(builder, "set", typed);
        }
        for (Object type : (Iterable<?>) removed) {
            Reflect.call(builder, "remove", type);
        }
        Reflect.call(tag, "remove", KEY);
        if (!(Boolean) Reflect.call(tag, "isEmpty")) {
            Reflect.call(builder, "set", customData,
                    Reflect.call(Reflect.gameClass(standItem, P + "world.item.component.CustomData"), "of", tag));
        }
        return new Object[] {registered.holderOf(id), Reflect.call(builder, "build")};
    }

    private static Object defaultMaxStack(Object item, Object maxStackType) throws ReflectiveOperationException {
        return Reflect.call(Reflect.call(item, "components"), "get", maxStackType);
    }

    private static boolean containsType(Object types, Object type) {
        for (Object t : (Iterable<?>) types) {
            if (t == type) {
                return true;
            }
        }
        return false;
    }

    /** The text the stand-in shows as its name (the same text the client language gives the registered item). */
    static String displayName(ItemSpec spec) {
        return spec.name() != null ? spec.name() : spec.customName();
    }

    private static final String P = "net.minecraft.";
}
