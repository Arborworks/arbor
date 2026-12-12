package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiCanvas;
import dev.danielstephenson.arbor.api.UiLimits;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.ArrayList;
import java.util.List;

/** Offline checks of the canvas primitive budget, the canvas node's limits and the API's wrapping default. */
final class CanvasBudgetChecks {
    private CanvasBudgetChecks() {}

    static void run() {
        var lines = new ArrayList<String>();
        var budget = new CanvasBudget(UiCanvas.MAX_PRIMITIVES, "mod screen t", lines::add);
        int drawn = 0;
        for (int i = 0; i < UiCanvas.MAX_PRIMITIVES + 500; i++) {
            if (budget.take()) {
                drawn++;
            }
        }
        check(drawn == UiCanvas.MAX_PRIMITIVES && UiCanvas.MAX_PRIMITIVES == 2000, "only the first 2000 draws of a frame count: " + drawn);
        check(lines.size() == 1 && lines.get(0).contains("2000"), "one log line when over budget: " + lines);
        budget.newFrame();
        check(budget.used() == 0 && budget.take(), "a new frame starts a new count");
        for (int i = 0; i < UiCanvas.MAX_PRIMITIVES + 5; i++) {
            budget.take();
        }
        check(lines.size() == 1, "the over-budget line is logged once, not every frame: " + lines);

        var ok = Ui.canvas(100, 50, c -> c.fill(0, 0, 1, 1, 0xFF000000));
        UiScreen.validate(ok);
        check(rejects(() -> Ui.canvas(0, 10, c -> { })), "a zero-width canvas is rejected");
        check(rejects(() -> Ui.canvas(10, UiLimits.MAX_CANVAS + 1, c -> { })), "an oversized canvas is rejected");
        check(rejects(() -> Ui.canvas(10, 10, null)), "a canvas without a painter is rejected");

        var canvas = new UiCanvas() {
            public int width() { return 100; }
            public int height() { return 50; }
            public int textWidth(String text) { return text.length() * 6; }
            public int lineHeight() { return 9; }
            public void fill(int x, int y, int w, int h, int color) { }
            public void fillGradient(int x, int y, int w, int h, int top, int bottom) { }
            public void outline(int x, int y, int w, int h, int color) { }
            public void text(String text, int x, int y, int color, boolean shadow, float scale) { }
            public void texture(String id, int x, int y, int w, int h, float u, float v, int rw, int rh, int tw, int th) { }
            public void item(String itemId, int x, int y) { }
        };
        List<String> wrapped = canvas.wrap("aaa bbb ccc", 42);
        check(wrapped.equals(List.of("aaa bbb", "ccc")), "wrap breaks at word boundaries: " + wrapped);
        System.out.println("CanvasBudgetChecks: PASS");
    }

    private static boolean rejects(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException | NullPointerException e) {
            return true;
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
