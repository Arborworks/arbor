package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * A piston is about to push or pull blocks. {@link #cancel()} makes the piston fail to move, the way a
 * piston blocked by obsidian does: nothing moves, nothing is destroyed, and the piston head does not extend.
 *
 * @since 0.6.0
 */
public interface PistonMoveEvent extends Cancellable {
    String dimension();

    /** The piston block itself. */
    BlockPos pos();

    /** {@code up}, {@code down}, {@code north}, {@code south}, {@code east} or {@code west}: the way the blocks travel. */
    String direction();

    /** True when the piston extends (pushes), false when it retracts (pulls a sticky piston's blocks). */
    boolean extending();

    /** The blocks that will move, at their positions before the move. */
    List<BlockPos> moved();

    /** The blocks that will be broken by the move (flowers, torches ...). */
    List<BlockPos> destroyed();
}
