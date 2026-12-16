package dev.danielstephenson.arbor.api;

/**
 * How a registered block behaves: an immutable description (no game types). The block is a plain
 * full cube with one state; see {@link Content#registerBlock} for what registering means and costs.
 *
 * @param name       the display name (client language entry {@code block.<mod>.<name>}), or null for the raw key
 * @param hardness   mining hardness (1.5 is stone, 0 breaks instantly)
 * @param resistance blast resistance (6 is stone)
 */
@Experimental
public record BlockSpec(String name, float hardness, float resistance) {
    public BlockSpec {
        if (hardness < 0 || resistance < 0) {
            throw new IllegalArgumentException("hardness and resistance must be >= 0");
        }
    }

    /** A stone-like block (hardness 1.5, resistance 6) with no display name. */
    public static BlockSpec stone() {
        return new BlockSpec(null, 1.5f, 6f);
    }

    public BlockSpec name(String text) {
        return new BlockSpec(text, hardness, resistance);
    }

    public BlockSpec strength(float hardness, float resistance) {
        return new BlockSpec(name, hardness, resistance);
    }
}
