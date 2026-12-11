package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.HudCanvas;
import dev.danielstephenson.arbor.api.HudCanvas.Anchor;
import java.util.ArrayList;
import java.util.List;

/** Offline checks that two mods drawing at the same HUD anchor stack instead of overlapping. */
final class HudStackChecks {
    private HudStackChecks() {}

    /** 427x240 canvas, 6 px per character, 9 high; records what is drawn. */
    private static final class Rec implements HudCanvas {
        final List<String> drawn = new ArrayList<>();
        @Override public int width() { return 427; }
        @Override public int height() { return 240; }
        @Override public int lineHeight() { return 9; }
        @Override public int textWidth(String t) { return 6 * t.length(); }
        @Override public void text(String t, int x, int y, int c) { text(t, x, y, c, true, 1f); }
        @Override public void text(String t, int x, int y, int c, boolean s, float k) { drawn.add(t + "@" + x + "," + y); }
        @Override public void fill(int x, int y, int w, int h, int c) { drawn.add("fill " + x + "," + y); }
    }

    static void run() {
        // The pure core: a lone mod is never moved, however many lines it draws.
        HudStack solo = new HudStack();
        check(solo.place("a", 4, 4, 60, 9, false) == 0 && solo.place("a", 4, 4, 60, 9, false) == 0
                && solo.place("a", 4, 16, 60, 9, false) == 0, "one mod is not moved, even overlapping itself");

        // Same spot, two mods: the second goes below the first, and keeps its own line spacing.
        HudStack s = new HudStack();
        s.place("a", 4, 4, 60, 9, false);
        s.place("a", 4, 16, 60, 9, false); // a occupies y 4..25 in total
        int dy = s.place("b", 4, 4, 60, 9, false);
        check(dy == 16 + 9 + HudStack.GAP - 4, "b starts below a's last line: " + dy);
        check(s.place("b", 4, 16, 60, 9, false) == dy, "b's next line moves with it");
        check(s.place("c", 4, 4, 60, 9, false) > dy, "a third mod stacks below the second");

        // Not overlapping (other side of the screen) means no move.
        check(s.place("d", 300, 4, 60, 9, false) == 0, "a line at the other side stays put");

        // Bottom-anchored: pushed up.
        HudStack b = new HudStack();
        b.place("a", 4, 200, 60, 9, true);
        check(b.place("b", 4, 200, 60, 9, true) == 200 - HudStack.GAP - 9 - 200, "bottom lines stack upward");

        // Empty boxes (an empty string, a zero-size fill) are never pushed by or push anything.
        HudStack e = new HudStack();
        e.place("a", 0, 0, 100, 20, false);
        check(e.place("b", 10, 5, 0, 9, false) == 0 && e.place("b", 10, 5, 5, -1, false) == 0,
                "empty boxes inside another mod's box do not move");
        check(e.place("c", 200, 0, 10, 10, false) == 0, "an empty box is not recorded");
        e.place("c", 50, 5, 0, 0, false);
        check(e.place("d", 50, 5, 5, 5, false) == 20 + HudStack.GAP - 5, "only real boxes block others");

        // Boxes that only touch (edge to edge) do not overlap.
        HudStack t = new HudStack();
        t.place("a", 0, 0, 10, 10, false);
        check(t.place("b", 10, 0, 10, 10, false) == 0 && t.place("b", 0, 10, 10, 10, false) == 0,
                "touching edges are not an overlap");

        // A push that lands on a third mod's box keeps going until it is clear (a: y 0..9, c: y 11..20).
        HudStack ch = new HudStack();
        ch.place("a", 0, 0, 10, 9, false);
        ch.place("c", 0, 11, 10, 9, false);
        check(ch.place("b", 0, 0, 10, 9, false) == 20 + HudStack.GAP, "a push past one mod goes past the next too");

        // Up and down shifts of one mod are independent; a bottom block moves as a whole.
        HudStack u = new HudStack();
        u.place("a", 4, 200, 60, 9, true);
        int up1 = u.place("b", 4, 200, 60, 9, true);
        check(u.place("b", 4, 189, 60, 9, true) == up1, "the next line above moves with the pushed one");
        check(u.place("b", 300, 4, 60, 9, false) == 0, "b's top-anchored line is unaffected by its bottom shift");

        // Through the canvas wrapper, plain text and anchored labels.
        Rec rec = new Rec();
        HudStack frame = new HudStack();
        HudCanvas a = new StackedHud(rec, frame, "a");
        HudCanvas m = new StackedHud(rec, frame, "b");
        a.text("arbor: 1 mod(s) loaded", 4, 4, 0xFFFFFF);
        m.text("second mod", 4, 4, 0xFFFFFF);
        check(rec.drawn.equals(List.of("arbor: 1 mod(s) loaded@4,4", "second mod@4,15")),
                "plain text at the same place stacks: " + rec.drawn);
        rec.drawn.clear();
        a.anchoredLabel("TOP RIGHT", Anchor.TOP_RIGHT, 4, 24, 0xFFFF55, true, 1f, 0xA0000000, 2);
        m.anchoredLabel("OTHER", Anchor.TOP_RIGHT, 4, 24, 0xFFFF55, true, 1f, 0xA0000000, 2);
        check(rec.drawn.equals(List.of("fill 365,24", "TOP RIGHT@367,26", "fill 389,39", "OTHER@391,41")),
                "same-anchor labels stack: " + rec.drawn);
        rec.drawn.clear();
        a.anchoredText("bottom", Anchor.BOTTOM_LEFT, 4, 4, 0xFFFFFF, true, 1f);
        m.anchoredText("bottom", Anchor.BOTTOM_LEFT, 4, 4, 0xFFFFFF, true, 1f);
        check(rec.drawn.equals(List.of("bottom@4,227", "bottom@4,216")), "bottom-anchored text stacks upward: " + rec.drawn);
        check(m.width() == 427 && m.height() == 240 && m.textWidth("ab") == 12 && m.lineHeight() == 9,
                "size queries are forwarded unchanged");
        System.out.println("HudStackChecks: PASS");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
