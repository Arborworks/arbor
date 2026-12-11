package dev.danielstephenson.arbor.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the HUD lines of different mods from drawing on top of each other. One instance per frame; pure
 * (no game types). Mods draw in a stable order (listener registration order). A mod's draw that overlaps
 * something an earlier mod already drew is moved away from it: down for the top and plain draws, up for
 * bottom-anchored ones. The move is remembered per mod and direction, so the rest of that mod's block
 * moves with it. A mod that overlaps nothing is never moved, so one mod's output is unchanged.
 */
final class HudStack {
    /** Free pixels left between a pushed block and what it was pushed past. */
    static final int GAP = 2;
    private static final int MAX_PASSES = 64;

    private record Placed(String mod, int x, int y, int w, int h) {
        boolean overlaps(int ox, int oy, int ow, int oh) {
            return x < ox + ow && ox < x + w && y < oy + oh && oy < y + h;
        }
    }

    private final List<Placed> placed = new ArrayList<>();
    private final Map<String, Integer> shifts = new HashMap<>();

    /**
     * Records a box of {@code w} by {@code h} at {@code x, y} drawn by {@code mod} and returns how far to
     * move it vertically (0 when it is clear; positive is down). {@code up} pushes away from a bottom edge.
     * An empty box (zero or negative size, e.g. an empty string) draws nothing: it gets the mod's current
     * shift but is not recorded, so it can neither be pushed by nor push anything.
     */
    int place(String mod, int x, int y, int w, int h, boolean up) {
        String key = mod + (up ? "^" : "v");
        int dy = shifts.getOrDefault(key, 0);
        if (w <= 0 || h <= 0) {
            return dy;
        }
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            Placed hit = null;
            for (Placed p : placed) {
                if (!p.mod().equals(mod) && p.overlaps(x, y + dy, w, h)) {
                    hit = p;
                    break;
                }
            }
            if (hit == null) {
                break;
            }
            dy = up ? hit.y() - GAP - h - y : hit.y() + hit.h() + GAP - y;
        }
        shifts.put(key, dy);
        placed.add(new Placed(mod, x, y + dy, w, h));
        return dy;
    }
}
