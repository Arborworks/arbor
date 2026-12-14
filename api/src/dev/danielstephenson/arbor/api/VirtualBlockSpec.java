package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a virtual block is: an immutable description (no game types). A virtual block is an ordinary vanilla block
 * state, the <em>stand-in</em>, plus an identity record Arbor keeps beside the world (design A0,
 * docs/design-registries.md); nothing is added to any game registry, so a vanilla client sees the stand-in and a
 * world that keeps the block stays valid without the mod. Not to be confused with {@link BlockSpec}, which describes
 * the EXPERIMENTAL <em>registered</em> block.
 *
 * <pre>{@code
 * VirtualBlockSpec.stand("minecraft:gold_block").name("Coin Vault").item("economy:vault")
 * }</pre>
 *
 * @param standIn          the vanilla block (or full state, e.g. {@code minecraft:crafter[crafting=true]}) the world holds
 * @param name             display name for messages, or null
 * @param item             the id of the virtual item that places this block and is dropped when it is broken, or null
 * @param dropInCreative   whether a creative player breaking the block gets the item dropped too (vanilla: no)
 * @param ignoredProperties properties of the stand-in state that may change without making the record stale, e.g.
 *                          {@code powered} on a button
 * @since 0.8.0
 */
public record VirtualBlockSpec(String standIn, String name, String item, boolean dropInCreative,
                               List<String> ignoredProperties) {
    private static final Pattern STATE = Pattern.compile("minecraft:[a-z0-9_./-]+(\\[[a-z0-9_=,]*])?");

    public VirtualBlockSpec {
        Objects.requireNonNull(standIn, "standIn");
        if (!STATE.matcher(standIn).matches()) {
            throw new IllegalArgumentException("standIn must be a vanilla block or state such as minecraft:gold_block: " + standIn);
        }
        ignoredProperties = List.copyOf(ignoredProperties);
    }

    /** A spec backed by the given vanilla block (a namespaced id, optionally with a state in brackets). */
    public static VirtualBlockSpec stand(String vanillaBlock) {
        return new VirtualBlockSpec(vanillaBlock, null, null, false, List.of());
    }

    public VirtualBlockSpec name(String text) {
        return new VirtualBlockSpec(standIn, text, item, dropInCreative, ignoredProperties);
    }

    /** The virtual item (an id from {@link Content#item}) that places this block and that breaking it drops. */
    public VirtualBlockSpec item(String itemId) {
        return new VirtualBlockSpec(standIn, name, itemId, dropInCreative, ignoredProperties);
    }

    public VirtualBlockSpec dropInCreative(boolean drop) {
        return new VirtualBlockSpec(standIn, name, item, drop, ignoredProperties);
    }

    /** State properties that vary in normal play (e.g. {@code powered}, {@code triggered}) and do not make a record stale. */
    public VirtualBlockSpec ignoring(String... properties) {
        return new VirtualBlockSpec(standIn, name, item, dropInCreative, List.of(properties));
    }

    /** The block id of the stand-in without a state, e.g. {@code minecraft:gold_block}. */
    public String standInBlock() {
        int b = standIn.indexOf('[');
        return b < 0 ? standIn : standIn.substring(0, b);
    }
}
