package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * The scoreboard sidebar (right side of the screen), the same for every player: a title and lines,
 * shown by vanilla clients without a client mod. It uses one scoreboard objective named
 * {@code arbor_sidebar}, which is removed again when the server stops, so nothing is left in the world.
 * Taking the slot replaces any objective a command put there. Server thread only.
 *
 * @since 0.2.0
 */
public interface Sidebar {
    /** Sets the title and shows the sidebar. */
    Sidebar title(String title);

    /** Replaces the lines, top first (the game shows 15; equal lines are kept apart by trailing spaces) and shows the sidebar. */
    Sidebar lines(List<String> lines);

    /** Same as {@link #lines(List)} with the lines given directly. */
    default Sidebar lines(String... lines) {
        return lines(List.of(lines));
    }

    /** Empties the slot and removes the objective. */
    void clear();
}
