package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.HudCanvas;

/** One mod's view of the frame's {@link HudCanvas}: everything it draws goes through {@link HudStack}. */
final class StackedHud implements HudCanvas {
    private final HudCanvas inner;
    private final HudStack stack;
    private final String mod;
    private final HudTextures textures;
    private boolean up;

    StackedHud(HudCanvas inner, HudStack stack, String mod) {
        this(inner, stack, mod, null);
    }

    StackedHud(HudCanvas inner, HudStack stack, String mod, HudTextures textures) {
        this.inner = inner;
        this.stack = stack;
        this.mod = mod;
        this.textures = textures;
    }

    @Override public void image(int slot, int[] argb, int width, int height, int x, int y, int scale) {
        HudTextures.validate(slot, argb, width, height, scale);
        if (textures == null || !(inner instanceof HudImageSink sink)) {
            throw new UnsupportedOperationException("HudCanvas.image is not available here");
        }
        int w = width * scale;
        int h = height * scale;
        int dy = stack.place(mod, x, y, w, h, up);
        sink.drawTexture(textures.prepare(mod, slot, argb, width, height), x, y + dy, w, h);
    }

    @Override public int width() { return inner.width(); }
    @Override public int height() { return inner.height(); }
    @Override public int textWidth(String text) { return inner.textWidth(text); }
    @Override public int lineHeight() { return inner.lineHeight(); }

    @Override public void text(String text, int x, int y, int color) {
        text(text, x, y, color, true, 1f);
    }

    @Override public void text(String text, int x, int y, int color, boolean shadow, float scale) {
        int w = (int) Math.ceil(inner.textWidth(text) * scale);
        int h = (int) Math.ceil(inner.lineHeight() * scale);
        inner.text(text, x, y + stack.place(mod, x, y, w, h, up), color, shadow, scale);
    }

    @Override public void fill(int x, int y, int width, int height, int color) {
        inner.fill(x, y + stack.place(mod, x, y, width, height, up), width, height, color);
    }

    @Override public void anchoredText(String text, Anchor a, int offsetX, int offsetY, int color, boolean shadow,
                                       float scale) {
        drawingFrom(a, () -> HudCanvas.super.anchoredText(text, a, offsetX, offsetY, color, shadow, scale));
    }

    @Override public void anchoredLabel(String text, Anchor a, int offsetX, int offsetY, int color, boolean shadow,
                                        float scale, int background, int padding) {
        drawingFrom(a, () -> HudCanvas.super.anchoredLabel(text, a, offsetX, offsetY, color, shadow, scale,
                background, padding));
    }

    /** Runs {@code draw} with the stacking direction of anchor {@code a}: up from a bottom edge, else down. */
    private void drawingFrom(Anchor a, Runnable draw) {
        up = a == Anchor.BOTTOM_LEFT || a == Anchor.BOTTOM_RIGHT;
        try {
            draw.run();
        } finally {
            up = false;
        }
    }
}
