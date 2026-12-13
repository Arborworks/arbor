package example.grove;

import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiCanvas;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.List;

/**
 * The Grove screen: a canvas that draws a {@link GroveTree} growing, using canvas pose (push, translate, rotate) for
 * every branch and a clip region for the meadow, plus a slider for the branching angle, a slider for the depth, a
 * season selector and a Regrow button. The painter runs every frame; growth and sway follow the wall clock.
 */
final class GroveScreen {
    static final int WIDTH = 320;
    static final int HEIGHT = 130;
    static final long GROW_MILLIS = 9000;
    private static final List<String> SEASONS = List.of("Spring", "Summer", "Autumn", "Winter");
    /** Stay well under UiCanvas.MAX_PRIMITIVES (2000); a freak tree with many branches stops drawing here. */
    private static final int BUDGET = 1700;

    private final ModLogger log;
    private long seed = 7;
    private int depth = 7;
    private double angle = 26;
    private int season = 1;
    private GroveTree tree;
    private long startMillis;
    private int loggedStage;
    private boolean logged;
    private int drawn;

    private GroveScreen(ModLogger log) {
        this.log = log;
        regrow(seed);
    }

    static UiScreen open(ModLogger log) {
        GroveScreen g = new GroveScreen(log);
        return UiScreen.builder("Grove")
                .root(Ui.column(
                        Ui.canvas(WIDTH, HEIGHT, g::paint),
                        Ui.spacer(0, 3),
                        Ui.row(Ui.slider("angle", "Angle", 8, 60, 1, g.angle).width(156), Ui.spacer(4, 0),
                                Ui.slider("depth", "Depth", GroveTree.MIN_DEPTH, GroveTree.MAX_DEPTH, 1, g.depth).width(156)),
                        Ui.spacer(0, 2),
                        Ui.row(Ui.cycle("season", "Season", SEASONS, g.season).width(130), Ui.spacer(4, 0),
                                Ui.button("regrow", "Regrow").width(90), Ui.spacer(4, 0),
                                Ui.button("close", "Close").width(90))))
                .onChange("angle", (client, state) -> {
                    g.angle = state.number("angle");
                    g.rebuild();
                })
                .onChange("depth", (client, state) -> {
                    g.depth = (int) Math.round(state.number("depth"));
                    g.rebuild();
                })
                .onChange("season", (client, state) -> {
                    g.season = state.index("season");
                    log.info("grove: season " + SEASONS.get(g.season));
                })
                .onClick("regrow", (client, state) -> g.regrow(g.seed * 31 + 11))
                .onClick("close", (client, state) -> {
                    log.info("grove: click close");
                    client.closeScreen();
                })
                .build();
    }

    private void rebuild() {
        tree = GroveTree.generate(seed, depth, angle);
        log.info("grove: tree seed " + seed + " depth " + tree.depth() + " angle " + (int) tree.spread() + " branches " + tree.branchCount());
    }

    private void regrow(long newSeed) {
        seed = newSeed;
        startMillis = System.currentTimeMillis();
        loggedStage = 0;
        rebuild();
        log.info("grove: regrow");
    }

    private double progress() {
        return Math.min(1.0, (System.currentTimeMillis() - startMillis) / (double) GROW_MILLIS);
    }

    private void paint(UiCanvas c) {
        double progress = progress();
        double t = (System.currentTimeMillis() - startMillis) / 1000.0;
        drawn = 0;
        boolean winter = season == 3;
        c.fillGradient(0, 0, WIDTH, HEIGHT, winter ? 0xFF6A7C98 : 0xFF4C86D8, winter ? 0xFFC8D4E4 : 0xFFBEE0F4);
        sun(c, t, winter);
        c.pushClip(3, 3, WIDTH - 6, HEIGHT - 6);
        // ground: a hill of two bands
        c.fill(0, HEIGHT - 18, WIDTH, 18, winter ? 0xFFE8EEF4 : 0xFF3E8A3A);
        c.fill(0, HEIGHT - 18, WIDTH, 3, winter ? 0xFFFFFFFF : 0xFF5CB04E);
        c.fill(0, HEIGHT - 8, WIDTH, 8, winter ? 0xFFCAD4E0 : 0xFF2E6B2C);
        // the tree: every branch is drawn in the pose of its parent's tip
        c.push();
        c.translate(WIDTH / 2f, HEIGHT - 14);
        branch(c, tree.trunk(), progress, t, new int[] {0});
        c.pop();
        if (season == 2) {
            fallingLeaves(c, t);
        }
        c.popClip();
        c.outline(0, 0, WIDTH, HEIGHT, 0xFF202020);
        c.text(SEASONS.get(season) + "  seed " + seed + "  " + tree.branchCount() + " branches", 8, 7, 0xFFFFFFFF, true, 1f);
        c.text((int) Math.round(progress * 100) + "%", WIDTH - 28, 7, 0xFFFFFFFF, true, 1f);
        if (!logged) {
            logged = true;
            log.info("grove: drawn " + c.width() + "x" + c.height());
        }
        int stage = (int) (progress * 4);
        if (stage > loggedStage) {
            loggedStage = stage;
            log.info("grove: growth " + stage * 25 + "% (" + drawn + " draws)");
        }
    }

    private static void sun(UiCanvas c, double t, boolean winter) {
        c.push();
        c.translate(WIDTH - 44, 34);
        c.rotate((float) (t * 12));
        int color = winter ? 0xFFF4F4FF : 0xFFFFE060;
        c.fill(-11, -11, 22, 22, color);
        c.rotate(45f);
        c.fill(-11, -11, 22, 22, color);
        c.pop();
    }

    private void branch(UiCanvas c, GroveTree.Branch b, double progress, double t, int[] tipIndex) {
        double g = GroveTree.grown(progress, b.level(), tree.depth());
        if (g <= 0 || drawn >= BUDGET) {
            return;
        }
        float len = (float) (b.length() * 25 * g);
        double sway = Math.sin(t * 1.3 + b.level() * 0.5) * (0.4 + b.level() * 0.45);
        c.push();
        c.rotate((float) (b.turn() + sway));
        int w = Math.max(1, (int) Math.round(b.width()));
        int bark = b.level() < 3 ? 0xFF6B4423 : (b.level() < 5 ? 0xFF7A5230 : 0xFF8B6840);
        c.fill(-w / 2, -Math.round(len), w, Math.round(len), bark);
        drawn++;
        c.translate(0, -len);
        for (GroveTree.Branch child : b.children()) {
            branch(c, child, progress, t, tipIndex);
        }
        if (b.isTip()) {
            leaves(c, g, tipIndex[0]++);
        }
        c.pop();
    }

    private void leaves(UiCanvas c, double g, int index) {
        if (g < 0.5 || drawn >= BUDGET) {
            return;
        }
        int s = (int) Math.round(2 + 3 * g);
        int h = index * 2654435 >>> 8;
        int color;
        switch (season) {
            case 0 -> color = new int[] {0xFFF4A8C8, 0xFFFFD0E0, 0xFF9CD86C, 0xFFE880AC}[h & 3];
            case 1 -> color = new int[] {0xFF2E8B2E, 0xFF3FA83A, 0xFF58C050, 0xFF25762A}[h & 3];
            case 2 -> color = new int[] {0xFFE07020, 0xFFC03018, 0xFFF0B020, 0xFFD85010}[h & 3];
            default -> color = new int[] {0xFFFFFFFF, 0xFFE8F0FF}[h & 1];
        }
        c.fill(-s / 2, -s / 2 - 1, s, s, color);
        drawn++;
    }

    private void fallingLeaves(UiCanvas c, double t) {
        for (int i = 0; i < 14; i++) {
            double phase = (t * 0.35 + i * 0.173) % 1.0;
            double x = WIDTH * ((i * 0.37 + 0.11) % 1.0) + Math.sin(t * 2 + i) * 10;
            double y = 20 + phase * (HEIGHT - 40);
            c.push();
            c.translate((float) x, (float) y);
            c.rotate((float) (t * 90 + i * 40));
            c.fill(-2, -1, 4, 3, i % 2 == 0 ? 0xFFE07020 : 0xFFF0B020);
            c.pop();
        }
    }
}
