package dev.danielstephenson.arbor.agent;

import java.util.Random;
import java.util.function.IntSupplier;

/**
 * What the tree theme draws on the title screen itself (docs/theme.md): a few dozen falling leaves between the
 * panorama and the buttons, and an "Arbor &lt;version&gt; · N mod(s)" line above the game's own version text. Leaves are
 * 8x8 sprites from {@code arbor:textures/gui/theme/leaves_sheet.png} (four side by side), drawn with the
 * extractor's {@code blit} under a translate/rotate/scale pose. Each frame costs one pose push per leaf and
 * one blit; the time spent is measured and logged now and then ({@code title decor: ...}).
 */
final class TitleDecor {
    static final String WORDMARK = "arbor:textures/gui/theme/wordmark.png";
    private static final int WORDMARK_TOP = 76;      // just under the 44 px logo that starts at y=30
    private static final int WORDMARK_MAX_H = 28;
    private static final int WORDMARK_W = 148;       // the pack's wordmark.png (2x of the largest size drawn)
    private static final int WORDMARK_H = 56;
    static final String SHEET = "arbor:textures/gui/theme/leaves_sheet.png";
    private static final int LEAVES = 36;
    private static final int SPRITES = 4;
    private static final int SHEET_W = 8 * SPRITES;
    private static final int VERSION_COLOR = 0xFFB9E37A;

    private static final class Leaf {
        float x, y, speed, phase, swayAmp, swaySpeed, angle, spin, scale;
        int sprite;
    }

    private final TreeTheme theme;
    private final IntSupplier modCount;
    private final Random random = new Random(26_3);
    private final Leaf[] leaves = new Leaf[LEAVES];
    private long last;
    private int lastW, lastH;
    private Object identifier, wordmark, pipeline;
    private long spentNanos;
    private int frames;

    TitleDecor(TreeTheme theme, IntSupplier modCount) {
        this.theme = theme;
        this.modCount = modCount;
    }

    /** Hook after the panorama, before the widgets: moves the leaves and draws them. */
    void drawLeaves(Object screen, Object extractor) {
        if (!theme.enabled()) {
            return;
        }
        long t0 = System.nanoTime();
        try {
            int w = (Integer) Facades.field(screen, "width");
            int h = (Integer) Facades.field(screen, "height");
            if (w <= 0 || h <= 0) {
                return;
            }
            float dt = last == 0 ? 0f : Math.min(0.1f, (t0 - last) / 1e9f);
            last = t0;
            if (w != lastW || h != lastH) {
                lastW = w;
                lastH = h;
                for (int i = 0; i < LEAVES; i++) {
                    leaves[i] = spawn(w, h, true);
                }
            }
            resolve(extractor);
            Object pose = Reflect.call(extractor, "pose");
            for (int i = 0; i < LEAVES; i++) {
                Leaf l = leaves[i];
                l.y += l.speed * dt;
                l.phase += l.swaySpeed * dt;
                l.angle += l.spin * dt;
                float x = l.x + (float) Math.sin(l.phase) * l.swayAmp;
                if (l.y > h + 8) {
                    leaves[i] = l = spawn(w, h, false);
                    x = l.x;
                }
                Reflect.call(pose, "pushMatrix");
                try {
                    Reflect.call(pose, "translate", x, l.y);
                    Reflect.call(pose, "rotate", l.angle);
                    Reflect.call(pose, "scale", l.scale, l.scale);
                    Reflect.call(extractor, "blit", pipeline, identifier, -4, -4, (float) (l.sprite * 8), 0f, 8, 8, 8, 8,
                            SHEET_W, 8);
                } finally {
                    Reflect.call(pose, "popMatrix");   // balanced even when a call throws, or every later frame drifts
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            once("leaves", e);
        } finally {
            spentNanos += System.nanoTime() - t0;
            if (++frames == 600) {
                ModLoader.log("title decor: leaves " + LEAVES + ", " + (spentNanos / frames / 1000) + " us per frame over "
                        + frames + " frames");
                spentNanos = 0;
                frames = 0;
            }
        }
    }

    /** Hook at the end of the title screen's drawing: the Arbor line above the game's version text. */
    void drawVersion(Object screen, Object extractor) {
        if (!theme.enabled()) {
            return;
        }
        try {
            int h = (Integer) Facades.field(screen, "height");
            Object font = Facades.field(screen, "font");
            drawWordmark(screen, extractor, h);
            int n = modCount.getAsInt();
            String line = "Arbor " + Versions.ARBOR + " · " + n + (n == 1 ? " mod" : " mods");
            Reflect.call(extractor, "text", font, line, 2, h - 20, VERSION_COLOR);
        } catch (ReflectiveOperationException | RuntimeException e) {
            once("version", e);
        }
    }

    /**
     * The "ARBOR" wordmark under the logo, where the game's "Java Edition" subtitle was (edition.png is blank
     * while the theme is on). It is as tall as the gap down to the first button allows (the buttons start at
     * height/4+48), at most 28 px, and skipped when the gap is under 12 px.
     */
    private void drawWordmark(Object screen, Object extractor, int h) throws ReflectiveOperationException {
        int w = (Integer) Facades.field(screen, "width");
        int gap = h / 4 + 48 - WORDMARK_TOP - 4;
        int dh = Math.min(WORDMARK_MAX_H, gap);
        if (dh < 12) {
            return;
        }
        resolve(extractor);
        int dw = Math.round(dh * (float) WORDMARK_W / WORDMARK_H);
        Reflect.call(extractor, "blit", pipeline, wordmark, (w - dw) / 2, WORDMARK_TOP, 0f, 0f, dw, dh, WORDMARK_W,
                WORDMARK_H, WORDMARK_W, WORDMARK_H);
    }

    private Leaf spawn(int w, int h, boolean anywhere) {
        Leaf l = new Leaf();
        l.x = random.nextFloat() * w;
        l.y = anywhere ? random.nextFloat() * h : -8 - random.nextFloat() * 24;
        l.speed = 9 + random.nextFloat() * 14;
        l.phase = random.nextFloat() * 6.28f;
        l.swayAmp = 6 + random.nextFloat() * 16;
        l.swaySpeed = 0.5f + random.nextFloat() * 0.9f;
        l.angle = random.nextFloat() * 6.28f;
        l.spin = (random.nextFloat() - 0.5f) * 2.4f;
        l.scale = random.nextInt(3) == 0 ? 2f : 1.5f;
        l.sprite = random.nextInt(SPRITES);
        return l;
    }

    private void resolve(Object extractor) throws ReflectiveOperationException {
        if (identifier != null) {
            return;
        }
        ClassLoader game = extractor.getClass().getClassLoader();
        identifier = Reflect.call(Class.forName("net.minecraft.resources.Identifier", false, game), "parse", SHEET);
        wordmark = Reflect.call(Class.forName("net.minecraft.resources.Identifier", false, game), "parse", WORDMARK);
        pipeline = Class.forName("net.minecraft.client.renderer.RenderPipelines", false, game).getField("GUI_TEXTURED")
                .get(null);
    }

    private boolean reported;

    private void once(String what, Exception e) {
        if (!reported) {
            reported = true;
            ModLoader.log("title decor: " + what + " not drawn: " + e);
        }
    }
}
