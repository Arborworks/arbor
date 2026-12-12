package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ScreenBuildContext;
import dev.danielstephenson.arbor.api.ScreenKind;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Widgets mods add to the game's own screens (title, pause, options). The agent hooks the end of each screen's
 * {@code init()} (hooks {@code title_screen_built}, {@code pause_screen_built}, {@code options_screen_built}); a
 * {@link Build} then lets listeners add buttons at a corner. The position is found here, not by the mod: starting
 * 4 GUI pixels from the corner, a button moves away from the corner until it clears every widget on the screen
 * ({@code Screen.children()}, each an {@code AbstractWidget} with {@code getX/getY/getWidth/getHeight}), so it
 * cannot overlap a vanilla widget even where another game version lays the screen out differently. Every widget
 * rectangle is logged ({@code screen-hooks: ...}) for the real-client proof script.
 */
final class ScreenHooks {
    private static final int MARGIN = 4;
    private static final int GAP = 2;
    private static final int HEIGHT = 20;
    private static final int MIN_WIDTH = 20;
    private static final int MAX_WIDTH = 200;

    private final ClientAccess client;

    ScreenHooks(ClientAccess client) {
        this.client = client;
    }

    /** The key mods' listeners are filed under in the event bus. */
    static String listenerKey(ScreenKind kind) {
        return "screen_built." + kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    Build begin(Object screen, ScreenKind kind) {
        return new Build(screen, kind);
    }

    /** A widget rectangle in GUI pixels. */
    record Rect(String label, int x, int y, int w, int h, boolean arbor) {
        boolean overlaps(Rect o) {
            return x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h;
        }
    }

    final class Build implements ScreenBuildContext {
        private final Object screen;
        private final ScreenKind kind;
        private final List<Rect> added = new ArrayList<>();

        private Build(Object screen, ScreenKind kind) {
            this.screen = screen;
            this.kind = kind;
        }

        Object screen() {
            return screen;
        }

        @Override public ScreenKind kind() {
            return kind;
        }

        @Override public int width() {
            return intField("width");
        }

        @Override public int height() {
            return intField("height");
        }

        private int intField(String name) {
            try {
                return (Integer) Facades.field(screen, name);
            } catch (RuntimeException e) {
                return 0;
            }
        }

        @Override
        public boolean addButton(String label, Corner corner, int width, Consumer<Client> onClick) {
            if (label == null || corner == null || onClick == null) {
                throw new IllegalArgumentException("label, corner and onClick are required");
            }
            int w = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width));
            try {
                int sw = width();
                int sh = height();
                boolean top = corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT;
                int x = corner == Corner.TOP_LEFT || corner == Corner.BOTTOM_LEFT ? MARGIN : sw - w - MARGIN;
                int y = top ? MARGIN : sh - HEIGHT - MARGIN;
                List<Rect> others = widgets(false);
                // move away from the corner past whatever is in the way (at most one pass per widget)
                for (int i = 0; i <= others.size() + 1; i++) {
                    Rect probe = new Rect(label, x, y, w, HEIGHT, true);
                    Rect hit = others.stream().filter(probe::overlaps).findFirst().orElse(null);
                    if (hit == null) {
                        break;
                    }
                    y = top ? hit.y() + hit.h() + GAP : hit.y() - HEIGHT - GAP;
                }
                Rect rect = new Rect(label, x, y, w, HEIGHT, true);
                if (x < 0 || y < 0 || x + w > sw || y + HEIGHT > sh || others.stream().anyMatch(rect::overlaps)) {
                    ModLoader.log("screen-hooks: " + kind + " no room for \"" + label + "\" at " + corner);
                    return false;
                }
                Object mc = client.minecraft();
                client.screens().addButton(screen, label, x, y, w, HEIGHT, () -> onClick.accept(client.client(mc)));
                added.add(rect);
                ModLoader.log("screen-hooks: " + kind + " added \"" + label + "\" at " + corner + " x=" + x + " y=" + y
                        + " w=" + w + " h=" + HEIGHT);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("screen-hooks: " + kind + " could not add \"" + label + "\": " + e);
                return false;
            }
        }

        /** After every listener ran: logs each widget's rectangle and how many overlaps involve an added button. */
        void finish() {
            try {
                List<Rect> all = widgets(true);
                int overlaps = 0;
                for (Rect r : all) {
                    ModLoader.log("screen-hooks: " + kind + " widget \"" + r.label() + "\" x=" + r.x() + " y=" + r.y()
                            + " w=" + r.w() + " h=" + r.h() + (r.arbor() ? " arbor" : ""));
                }
                for (Rect a : added) {
                    for (Rect o : all) {
                        if (!o.arbor() && a.overlaps(o)) {
                            overlaps++;
                        }
                    }
                }
                ModLoader.log("screen-hooks: " + kind + " built: " + all.size() + " widget(s), " + added.size()
                        + " added, overlaps=" + overlaps + ", screen " + width() + "x" + height());
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("screen-hooks: " + kind + " could not list the widgets: " + e);
            }
        }

        /** The visible widgets on the screen (the buttons added through this build are marked {@code arbor}). */
        private List<Rect> widgets(boolean marked) throws ReflectiveOperationException {
            List<Rect> out = new ArrayList<>();
            for (Object child : (List<?>) Reflect.call(screen, "children")) {
                if (child == null || !hasMethod(child, "getWidth") || Boolean.FALSE.equals(Facades.field(child, "visible"))) {
                    continue; // not a widget (a list or a layout listener), or hidden
                }
                int x = (Integer) Reflect.call(child, "getX");
                int y = (Integer) Reflect.call(child, "getY");
                int w = (Integer) Reflect.call(child, "getWidth");
                int h = (Integer) Reflect.call(child, "getHeight");
                String label = String.valueOf(Reflect.call(Reflect.call(child, "getMessage"), "getString"));
                boolean ours = marked && added.stream().anyMatch(a -> a.x() == x && a.y() == y && a.w() == w && a.h() == h
                        && a.label().equals(label));
                out.add(new Rect(label, x, y, w, h, ours));
            }
            return out;
        }

        private boolean hasMethod(Object o, String name) {
            for (java.lang.reflect.Method m : o.getClass().getMethods()) {
                if (m.getName().equals(name)) {
                    return true;
                }
            }
            return false;
        }
    }
}
