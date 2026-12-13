package example.grove;

/** Checks of the pure generator; run by {@code ./gradlew :examples:grove:groveTest} (part of check). */
public final class GroveTreeCheck {
    private GroveTreeCheck() {
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            System.err.println("GroveTreeCheck FAILED: " + what);
            System.exit(1);
        }
    }

    public static void main(String[] args) {
        GroveTree a = GroveTree.generate(42, 7, 28);
        GroveTree b = GroveTree.generate(42, 7, 28);
        check(a.trunk().equals(b.trunk()), "same seed, depth and spread must give an equal tree");
        check(!a.trunk().equals(GroveTree.generate(43, 7, 28).trunk()), "another seed must give another tree");
        check(!a.trunk().equals(GroveTree.generate(42, 7, 40).trunk()), "another spread must give another tree");
        check(a.trunk().level() == 0 && a.trunk().length() == 1.0, "trunk is level 0, unit length");
        check(GroveTree.generate(1, 99, 28).depth() == GroveTree.MAX_DEPTH, "depth clamps to the maximum");
        check(GroveTree.generate(1, -5, 28).depth() == GroveTree.MIN_DEPTH, "depth clamps to the minimum");
        for (long seed = 0; seed < 200; seed++) {
            GroveTree t = GroveTree.generate(seed, GroveTree.MAX_DEPTH, 70);
            // 3 children at most per branch: bounded well under the canvas budget of 2000 primitives (2 per branch + leaves)
            int max = (int) ((Math.pow(3, GroveTree.MAX_DEPTH) - 1) / 2);
            check(t.branchCount() >= (1 << GroveTree.MAX_DEPTH) - 1 && t.branchCount() <= max, "branch count in range for seed " + seed);
            check(maxLevel(t.trunk()) == GroveTree.MAX_DEPTH - 1, "deepest level is depth - 1");
        }
        // typical trees stay inside the draw budget: depth 8 averages about 1.2 * 255 branches
        long total = 0;
        for (long seed = 0; seed < 200; seed++) {
            total += GroveTree.generate(seed, 8, 28).branchCount();
        }
        check(total / 200 < 400, "average depth 8 tree has fewer than 400 branches");
        check(GroveTree.grown(0, 0, 7) == 0 && GroveTree.grown(1, 6, 7) == 1, "growth starts at 0 and ends complete");
        check(GroveTree.grown(0.3, 0, 7) >= GroveTree.grown(0.3, 1, 7), "inner levels grow before outer ones");
        System.out.println("GroveTreeCheck: ok");
    }

    private static int maxLevel(GroveTree.Branch b) {
        int m = b.level();
        for (GroveTree.Branch c : b.children()) {
            m = Math.max(m, maxLevel(c));
        }
        return m;
    }
}
