package example.grove;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The pure part of Grove: a recursive-branch tree that depends only on {@code (seed, depth, spreadDegrees)}. It knows
 * nothing about drawing; {@link GroveScreen} walks it with canvas pose calls. Angles are degrees, clockwise, relative
 * to the parent branch; a trunk points straight up.
 */
public final class GroveTree {
    public static final int MIN_DEPTH = 2;
    public static final int MAX_DEPTH = 8;

    /** One branch: grows from its base along its own direction, then its children start at its tip. */
    public record Branch(int level, double length, double width, double turn, List<Branch> children) {
        public boolean isTip() {
            return children.isEmpty();
        }

        /** Number of branches in this subtree, itself included. */
        public int count() {
            int n = 1;
            for (Branch c : children) {
                n += c.count();
            }
            return n;
        }
    }

    private final Branch trunk;
    private final long seed;
    private final int depth;
    private final double spread;

    private GroveTree(long seed, int depth, double spread, Branch trunk) {
        this.seed = seed;
        this.depth = depth;
        this.spread = spread;
        this.trunk = trunk;
    }

    /** Builds the tree: same arguments, same tree. {@code depth} is clamped to {@link #MIN_DEPTH}..{@link #MAX_DEPTH}. */
    public static GroveTree generate(long seed, int depth, double spreadDegrees) {
        int d = Math.max(MIN_DEPTH, Math.min(MAX_DEPTH, depth));
        double s = Math.max(5, Math.min(70, spreadDegrees));
        Random rng = new Random(seed);
        double trunkTurn = (rng.nextDouble() - 0.5) * 6;
        return new GroveTree(seed, d, s, branch(rng, 0, d, 1.0, 6.0, trunkTurn, s));
    }

    private static Branch branch(Random rng, int level, int maxLevel, double length, double width, double turn, double spread) {
        List<Branch> kids = new ArrayList<>();
        if (level + 1 < maxLevel) {
            double childLength = length * (0.70 + rng.nextDouble() * 0.12);
            double childWidth = Math.max(1, width * 0.74);
            int count = rng.nextInt(12) == 0 ? 3 : 2; // now and then a third, central branch
            for (int i = 0; i < count; i++) {
                double side = count == 3 ? (i - 1) : (i == 0 ? -1 : 1);
                double jitter = (rng.nextDouble() - 0.5) * spread * 0.5;
                kids.add(branch(rng, level + 1, maxLevel, childLength, childWidth, side * spread + jitter, spread));
            }
        }
        return new Branch(level, length, width, turn, List.copyOf(kids));
    }

    public Branch trunk() {
        return trunk;
    }

    public long seed() {
        return seed;
    }

    public int depth() {
        return depth;
    }

    public double spread() {
        return spread;
    }

    public int branchCount() {
        return trunk.count();
    }

    /**
     * How much of a branch of the given {@code level} is grown when the whole tree is {@code progress} (0..1) grown: a
     * level starts when the one below it is half done, so the tree grows from the trunk out.
     */
    public static double grown(double progress, int level, int depth) {
        double p = Math.max(0, Math.min(1, progress)) * (depth + 1) / 2.0;
        double local = p - level * 0.5;
        return Math.max(0, Math.min(1, local));
    }
}
