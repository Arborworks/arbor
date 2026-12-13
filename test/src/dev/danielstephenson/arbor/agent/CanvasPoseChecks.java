package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.UiCanvas;
import java.util.HashSet;
import java.util.Set;

/**
 * Offline abuse checks of the canvas pose and clip API against a fake extractor that counts the game calls: too many
 * draw calls, unbalanced push/pop and pushClip/popClip, nesting limits, huge or non-finite scale and translate.
 */
final class CanvasPoseChecks {
    private CanvasPoseChecks() {}

    /** Stands in for {@code Matrix3x2fStack}; counts the open levels. */
    public static final class FakeStack {
        int depth;
        int maxDepth;
        int underflows;
        public Object pushMatrix() { depth++; maxDepth = Math.max(maxDepth, depth); return this; }
        public Object popMatrix() { if (depth == 0) { underflows++; } else { depth--; } return this; }
        public Object translate(float x, float y) { return this; }
        public Object scale(float x, float y) { return this; }
        public Object rotate(float r) { return this; }
    }

    /** Stands in for {@code GuiGraphicsExtractor}. */
    public static final class FakeExtractor {
        final FakeStack stack = new FakeStack();
        int scissors;
        int maxScissors;
        int fills;
        public FakeStack pose() { return stack; }
        public void enableScissor(int a, int b, int c, int d) { scissors++; maxScissors = Math.max(maxScissors, scissors); }
        public void disableScissor() { scissors--; }
        public void fill(int a, int b, int c, int d, int color) { fills++; }
    }

    /** Stands in for {@code Font}. */
    public static final class FakeFont {
        int lineHeight = 9;
    }

    static void run() {
        var ex = new FakeExtractor();
        var reported = new HashSet<String>();
        var budget = new CanvasBudget(UiCanvas.MAX_PRIMITIVES, "pose test", reported::add);
        var canvas = new GameCanvas(ex, new FakeFont(), 100, 50, budget, reported);

        // an overflowing draw count: the extractor sees only the budget
        canvas.clippedAt(5, 5, () -> {
            for (int i = 0; i < 3000; i++) {
                canvas.fill(0, 0, 1, 1, 0xFF000000);
            }
        });
        check(ex.fills == UiCanvas.MAX_PRIMITIVES, "3000 draws reach the game " + ex.fills + " times");
        check(balanced(ex), "pose and scissor balanced after the painter");
        check(ex.scissors == 0 && ex.maxScissors == 1, "the canvas rectangle is the one scissor: " + ex.maxScissors);

        // unbalanced pushes and clips are closed with one log line each time they happen
        reported.clear();
        canvas.clippedAt(0, 0, () -> {
            canvas.push();
            canvas.push();
            canvas.pushClip(1, 1, 10, 10);
            canvas.pushClip(2, 2, 5, 5);
        });
        check(balanced(ex), "unbalanced push/pushClip are closed: pose " + ex.stack.depth + ", scissor " + ex.scissors);
        check(ex.stack.underflows == 0, "no pop below zero reached the game");
        check(reported.stream().anyMatch(s -> s.startsWith("unbalanced 2/2")), "one line for the unbalanced painter: " + reported);

        // pops without pushes are ignored (and logged once)
        reported.clear();
        canvas.clippedAt(0, 0, () -> {
            canvas.pop();
            canvas.pop();
            canvas.popClip();
            canvas.popClip();
        });
        check(balanced(ex) && ex.stack.underflows == 0, "extra pop/popClip never reach the game");
        check(reported.contains("pop without push") && reported.contains("popClip without push") && reported.size() == 2,
                "extra pops log once each: " + reported);

        // nesting limits
        check(throwsOn(() -> canvas.clippedAt(0, 0, () -> { for (int i = 0; i <= UiCanvas.MAX_POSE_DEPTH; i++) canvas.push(); }),
                IllegalStateException.class), "push deeper than the limit throws");
        check(balanced(ex), "the over-deep painter was unwound: " + ex.stack.depth);
        check(ex.stack.maxDepth <= UiCanvas.MAX_POSE_DEPTH + 1, "the game never saw more than the limit: " + ex.stack.maxDepth);
        check(UiCanvas.MAX_POSE_DEPTH + 4 <= 16, "the limit leaves room for the loader's own pushes under a 16-deep game stack");
        check(throwsOn(() -> canvas.clippedAt(0, 0, () -> { for (int i = 0; i <= UiCanvas.MAX_CLIP_DEPTH; i++) canvas.pushClip(0, 0, 9, 9); }),
                IllegalStateException.class), "pushClip deeper than the limit throws");
        check(balanced(ex), "the over-deep clips were unwound: " + ex.scissors);

        // huge or odd transforms
        canvas.clippedAt(0, 0, () -> {
            check(throwsOn(() -> canvas.scale(1000f, 1f), IllegalArgumentException.class), "scale 1000 rejected");
            check(throwsOn(() -> canvas.scale(0f, 1f), IllegalArgumentException.class), "scale 0 rejected");
            check(throwsOn(() -> canvas.scale(-1f, 1f), IllegalArgumentException.class), "negative scale rejected");
            check(throwsOn(() -> canvas.scale(Float.NaN, 1f), IllegalArgumentException.class), "NaN scale rejected");
            check(throwsOn(() -> canvas.translate(Float.POSITIVE_INFINITY, 0f), IllegalArgumentException.class), "infinite translate rejected");
            check(throwsOn(() -> canvas.translate(1e9f, 0f), IllegalArgumentException.class), "translate 1e9 rejected");
            check(throwsOn(() -> canvas.rotate(Float.NaN), IllegalArgumentException.class), "NaN rotation rejected");
            canvas.push();
            canvas.scale(16f, 16f);
            check(throwsOn(() -> canvas.scale(16f, 16f), IllegalArgumentException.class), "nested scale beyond 64x total rejected");
            canvas.pop();
            canvas.push();
            canvas.scale(8f, 8f);
            canvas.pop();
            canvas.scale(2f, 2f); // the popped level's 16x is forgotten
            canvas.scale(2f, 2f);
        });
        check(balanced(ex), "pose balanced after the transform abuse");
        System.out.println("CanvasPoseChecks: PASS");
    }

    private static boolean balanced(FakeExtractor ex) {
        return ex.stack.depth == 0 && ex.scissors == 0;
    }

    private static boolean throwsOn(Runnable r, Class<? extends RuntimeException> type) {
        try {
            r.run();
            return false;
        } catch (RuntimeException e) {
            return type.isInstance(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
