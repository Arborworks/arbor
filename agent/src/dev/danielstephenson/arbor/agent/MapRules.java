package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.MapImage;
import java.util.List;

/**
 * The rules of picture maps that need no game: which saved-map centre marks a map as made by a mod, and what a name
 * and lore may contain. Pure code with its own unit checks.
 *
 * <p>A picture map is a locked scale-0 overworld map whose centre is far outside the world. Vanilla gives a map the
 * centre of the 128-block square the player stood in, so a centre beyond the world border (30 million blocks) cannot
 * come from an ordinary map, and a cartography table copies the saved data's centre only for a map it locks, which it
 * never does to an already locked map. The two centre numbers carry 30 bits of the mod id's {@code String.hashCode}, so
 * one mod does not touch another mod's pictures (two ids with the same 30 bits would; the check is for honesty, not
 * security).
 */
final class MapRules {
    /** Added to each 15-bit half of the owner tag so the centre is at least 38 million blocks away. */
    static final int FAR = 300_000;
    static final int BLOCKS_PER_STEP = 128;

    private MapRules() {}

    /** The saved map's centre (x, z) for pictures of this mod. */
    static int[] center(String modId) {
        int h = modId.hashCode();
        return new int[] {(FAR + (h & 0x7FFF)) * BLOCKS_PER_STEP, (FAR + ((h >>> 15) & 0x7FFF)) * BLOCKS_PER_STEP};
    }

    /** Whether a saved map with this centre carries the mark of this mod. */
    static boolean isMarked(String modId, int centerX, int centerZ) {
        int[] c = center(modId);
        return c[0] == centerX && c[1] == centerZ;
    }

    /** Whether the centre could belong to any mod (what an ordinary map never has). */
    static boolean isFar(int centerX, int centerZ) {
        return Math.abs((long) centerX) > 30_000_000L && Math.abs((long) centerZ) > 30_000_000L;
    }

    /** Throws IllegalArgumentException for a name or lore that {@link MapImage#give} refuses. */
    static void checkText(String name, List<String> lore) {
        if (name != null) {
            checkLine(name, MapImage.MAX_NAME, "name");
        }
        if (lore != null) {
            if (lore.size() > MapImage.MAX_LORE_LINES) {
                throw new IllegalArgumentException("at most " + MapImage.MAX_LORE_LINES + " lore lines: " + lore.size());
            }
            for (String line : lore) {
                checkLine(line, MapImage.MAX_LORE, "lore line");
            }
        }
    }

    private static void checkLine(String text, int max, String what) {
        if (text == null) {
            throw new IllegalArgumentException("a " + what + " is null");
        }
        if (text.length() > max) {
            throw new IllegalArgumentException("a " + what + " is at most " + max + " characters: " + text.length());
        }
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) {
                throw new IllegalArgumentException("a " + what + " has a control character at " + i);
            }
        }
    }
}
