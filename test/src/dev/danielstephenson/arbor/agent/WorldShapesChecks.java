package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.WorldCanvas;
import java.util.ArrayList;

/** Offline checks of the world canvas argument rules and its per-frame budget. */
final class WorldShapesChecks {
    private WorldShapesChecks() {}

    static void run() {
        check(WorldShapes.opaque(0x00FF0000) == 0xFFFF0000, "alpha 0 becomes opaque");
        check(WorldShapes.opaque(0x80FF0000) == 0x80FF0000, "a set alpha is kept");
        check(WorldShapes.width(0f) == 1f && WorldShapes.width(99f) == 16f && WorldShapes.width(Float.NaN) == 1f
                && WorldShapes.width(3f) == 3f, "line width clamps to 1..16");
        check(WorldShapes.scale(0f) == 0.25f && WorldShapes.scale(100f) == 4f && WorldShapes.scale(Float.NaN) == 1f,
                "label scale clamps to 0.25..4");
        check(WorldShapes.label(null).isEmpty(), "null label is empty");
        check(WorldShapes.label("x".repeat(500)).length() == WorldCanvas.MAX_LABEL, "label is cut");
        WorldShapes.finite(1, -2, 3.5);
        boolean threw = false;
        try {
            WorldShapes.finite(0, Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "NaN coordinate is rejected");
        threw = false;
        try {
            WorldShapes.finite(Double.POSITIVE_INFINITY);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "infinite coordinate is rejected");
        var lines = new ArrayList<String>();
        var budget = new CanvasBudget(WorldCanvas.MAX_SHAPES, "world drawing of t", lines::add);
        int drawn = 0;
        for (int i = 0; i < WorldCanvas.MAX_SHAPES + 100; i++) {
            if (budget.take()) {
                drawn++;
            }
        }
        check(drawn == 512 && lines.size() == 1, "512 shapes a frame, one log line: " + drawn + " " + lines);
        check(WorldCanvas.POLICY_KEY.equals("worlddraw"), "policy key");
        FeaturePolicies.checkKey(WorldCanvas.POLICY_KEY);
        System.out.println("WorldShapesChecks: PASS");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("WorldShapesChecks: " + what);
        }
    }
}
