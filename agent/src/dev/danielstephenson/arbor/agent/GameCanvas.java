package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.UiCanvas;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * A {@link UiCanvas} over one frame's {@code GuiGraphicsExtractor} (game names from javap on the 26.3 client jar):
 * {@code fill(x0, y0, x1, y1, color)}, {@code fillGradient(x0, y0, x1, y1, from, to)}, {@code outline(x, y, w, h, color)},
 * {@code text(Font, String, x, y, color, shadow)}, {@code blit(RenderPipeline, Identifier, x, y, float u, float v, w, h,
 * regionW, regionH, textureW, textureH)} with {@code RenderPipelines.GUI_TEXTURED}, {@code item(ItemStack, x, y)},
 * {@code pose()} (a {@code Matrix3x2fStack}: {@code pushMatrix/popMatrix/translate/scale}); items come from
 * {@code BuiltInRegistries.ITEM} ({@code containsKey/getValue(Identifier)}) and {@code new ItemStack(ItemLike)}.
 * Every draw call takes one primitive from the {@link CanvasBudget}. Game objects never reach a mod.
 */
final class GameCanvas implements UiCanvas {
    private final Object extractor;
    private final Object font;
    private final int width;
    private final int height;
    private final int lineHeight;
    private final CanvasBudget budget;
    private final ClassLoader loader;
    private final Set<String> reported;
    private static final int MAX_STACKS = 256;
    /** Small LRU of resolved item stacks (known ids only); cleared on the title screen. */
    private static final Map<String, Object> STACKS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
            return size() > MAX_STACKS;
        }
    };

    /** Forgets cached item stacks (world or registry change). */
    static void clearCaches() {
        synchronized (STACKS) {
            STACKS.clear();
        }
    }

    GameCanvas(Object extractor, Object font, int width, int height, CanvasBudget budget, Set<String> reported) {
        this.extractor = extractor;
        this.font = font;
        this.width = width;
        this.height = height;
        this.budget = budget;
        this.reported = reported;
        this.loader = extractor.getClass().getClassLoader();
        Object lh = Facades.field(font, "lineHeight");
        this.lineHeight = lh instanceof Integer i ? i : 9;
    }

    /**
     * Runs {@code draw} with the origin moved to {@code x, y} and everything clipped to the canvas rectangle
     * (the extractor's scissor, which {@code enableScissor} intersects with the clips already active). Pose and clip
     * levels the painter left open are closed afterwards, with one log line.
     */
    void clippedAt(int x, int y, Runnable draw) {
        originX = x;
        originY = y;
        Object pose = call(extractor, "pose");
        call(pose, "pushMatrix");
        try {
            call(pose, "translate", (float) x, (float) y);
            call(extractor, "enableScissor", 0, 0, width, height);
            try {
                draw.run();
            } finally {
                finish();
                call(extractor, "disableScissor");
            }
        } finally {
            call(pose, "popMatrix");
        }
    }

    /** Closes the pose and clip levels a painter left open (one log line), so one painter cannot affect the next. */
    void finish() {
        if (poseDepth > 0 || clipDepth > 0) {
            once("unbalanced " + poseDepth + "/" + clipDepth, "canvas: painter returned with " + poseDepth
                    + " unpopped push(es) and " + clipDepth + " unpopped pushClip(s); closed automatically");
        }
        while (clipDepth > 0) {
            popClip();
        }
        while (poseDepth > 0) {
            pop();
        }
    }

    // ---- pose and clip ----

    private static final float MAX_TRANSLATE = 100_000f;
    /** Per pose level: the product of the larger / smaller factor of every scale() so far (bounds the real stretch, rotated or not). */
    private final double[] hi = new double[UiCanvas.MAX_POSE_DEPTH + 1];
    private final double[] lo = new double[UiCanvas.MAX_POSE_DEPTH + 1];
    private int poseDepth;
    private int clipDepth;

    {
        hi[0] = 1;
        lo[0] = 1;
    }

    @Override public void push() {
        if (poseDepth >= UiCanvas.MAX_POSE_DEPTH) {
            throw new IllegalStateException("canvas pose nesting is limited to " + UiCanvas.MAX_POSE_DEPTH);
        }
        call(call(extractor, "pose"), "pushMatrix");
        hi[poseDepth + 1] = hi[poseDepth];
        lo[poseDepth + 1] = lo[poseDepth];
        poseDepth++;
    }

    @Override public void pop() {
        if (poseDepth == 0) {
            once("pop without push", "canvas: pop() without a matching push() ignored");
            return;
        }
        poseDepth--;
        call(call(extractor, "pose"), "popMatrix");
    }

    @Override public void translate(float dx, float dy) {
        if (!(Math.abs(dx) <= MAX_TRANSLATE) || !(Math.abs(dy) <= MAX_TRANSLATE)) {
            throw new IllegalArgumentException("translate must be finite and within " + MAX_TRANSLATE + ": " + dx + ", " + dy);
        }
        call(call(extractor, "pose"), "translate", dx, dy);
    }

    @Override public void scale(float sx, float sy) {
        float low = 1f / UiCanvas.MAX_SCALE;
        if (!(sx >= low && sx <= UiCanvas.MAX_SCALE && sy >= low && sy <= UiCanvas.MAX_SCALE)) {
            throw new IllegalArgumentException("scale factors must be within " + low + ".." + UiCanvas.MAX_SCALE + ": " + sx + ", " + sy);
        }
        double total = hi[poseDepth] * Math.max(sx, sy);
        double smallest = lo[poseDepth] * Math.min(sx, sy);
        if (total > UiCanvas.MAX_TOTAL_SCALE || smallest < 1.0 / UiCanvas.MAX_TOTAL_SCALE) {
            throw new IllegalArgumentException("total scale must stay within 1/" + UiCanvas.MAX_TOTAL_SCALE + ".."
                    + UiCanvas.MAX_TOTAL_SCALE);
        }
        hi[poseDepth] = total;
        lo[poseDepth] = smallest;
        call(call(extractor, "pose"), "scale", sx, sy);
    }

    @Override public void rotate(float degrees) {
        if (!Float.isFinite(degrees)) {
            throw new IllegalArgumentException("rotation must be finite: " + degrees);
        }
        call(call(extractor, "pose"), "rotate", (float) Math.toRadians(degrees));
    }

    @Override public void pushClip(int x, int y, int w, int h) {
        if (clipDepth >= UiCanvas.MAX_CLIP_DEPTH) {
            throw new IllegalStateException("canvas clip nesting is limited to " + UiCanvas.MAX_CLIP_DEPTH);
        }
        clipDepth++;
        call(extractor, "enableScissor", x, y, x + Math.max(w, 0), y + Math.max(h, 0));
    }

    @Override public void popClip() {
        if (clipDepth == 0) {
            once("popClip without push", "canvas: popClip() without a matching pushClip() ignored");
            return;
        }
        clipDepth--;
        call(extractor, "disableScissor");
    }

    /** Screen position of the canvas origin: the entity renderer takes screen coordinates and ignores the pose. */
    private int originX;
    private int originY;

    @Override public void player(int x, int y, int w, int h, int scale, float lookX, float lookY) {
        if (scale < 1 || scale > 500) {
            throw new IllegalArgumentException("player scale must be 1..500: " + scale);
        }
        if (!Float.isFinite(lookX) || !Float.isFinite(lookY)) {
            once("player look", "canvas: player() look direction is not finite, skipped");
            return;
        }
        if (!budget.take()) {
            return;
        }
        Object minecraft = GameAccess.unchecked("Minecraft.getInstance", () ->
                Class.forName("net.minecraft.client.Minecraft", false, loader).getMethod("getInstance").invoke(null));
        Object player = Facades.field(minecraft, "player");
        if (player == null) {
            return;
        }
        Class<?> screen = game("net.minecraft.client.gui.screens.inventory.InventoryScreen");
        Object[] args = {extractor, originX + x, originY + y, originX + x + w, originY + y + h, scale, 0.0625f, lookX, lookY, player};
        GameAccess.unchecked("InventoryScreen.extractEntityInInventoryFollowsMouse", () ->
                Reflect.call(screen, "extractEntityInInventoryFollowsMouse", args));
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public int lineHeight() { return lineHeight; }

    @Override public int textWidth(String text) {
        return (Integer) call(font, "width", text);
    }

    @Override public void fill(int x, int y, int w, int h, int color) {
        if (budget.take()) {
            call(extractor, "fill", x, y, x + w, y + h, opaque(color));
        }
    }

    @Override public void fillGradient(int x, int y, int w, int h, int topColor, int bottomColor) {
        if (budget.take()) {
            call(extractor, "fillGradient", x, y, x + w, y + h, opaque(topColor), opaque(bottomColor));
        }
    }

    @Override public void outline(int x, int y, int w, int h, int color) {
        if (budget.take()) {
            call(extractor, "outline", x, y, w, h, opaque(color));
        }
    }

    @Override public void text(String text, int x, int y, int color, boolean shadow, float scale) {
        if (!(scale > 0f) || scale > 16f) {
            throw new IllegalArgumentException("text scale must be above 0 and at most 16: " + scale);
        }
        if (!budget.take()) {
            return;
        }
        if (scale == 1f) {
            call(extractor, "text", font, text, x, y, opaque(color), shadow);
            return;
        }
        Object pose = call(extractor, "pose");
        call(pose, "pushMatrix");
        try {
            call(pose, "scale", scale, scale);
            call(extractor, "text", font, text, Math.round(x / scale), Math.round(y / scale), opaque(color), shadow);
        } finally {
            call(pose, "popMatrix");
        }
    }

    @Override public void texture(String id, int x, int y, int w, int h, float u, float v, int regionWidth,
                                  int regionHeight, int textureWidth, int textureHeight) {
        if (textureWidth <= 0 || textureHeight <= 0 || !Float.isFinite(u) || !Float.isFinite(v)) {
            once("texture size", "canvas: texture() needs a positive texture size and finite u/v, skipped");
            return;
        }
        if (!budget.take()) {
            return;
        }
        Object identifier;
        try {
            identifier = call(game("net.minecraft.resources.Identifier"), "parse", id);
        } catch (RuntimeException e) {
            once("texture id " + id, "canvas: bad texture id '" + id + "' (" + e.getMessage() + ")");
            return;
        }
        Object pipeline = GameAccess.unchecked("RenderPipelines.GUI_TEXTURED", () ->
                Class.forName("net.minecraft.client.renderer.RenderPipelines", false, loader).getField("GUI_TEXTURED").get(null));
        call(extractor, "blit", pipeline, identifier, x, y, u, v, w, h, regionWidth, regionHeight, textureWidth, textureHeight);
    }

    @Override public void item(String itemId, int x, int y) {
        if (!budget.take()) {
            return;
        }
        Object stack = stack(itemId);
        if (stack != null) {
            call(extractor, "item", stack, x, y);
        }
    }

    private Object stack(String itemId) {
        synchronized (STACKS) {
            Object cached = STACKS.get(itemId);
            if (cached != null) {
                return cached;
            }
        }
        Object stack = null;
        try {
            Object id = call(game("net.minecraft.resources.Identifier"), "parse", itemId);
            Object registry = GameAccess.unchecked("BuiltInRegistries.ITEM", () ->
                    Class.forName("net.minecraft.core.registries.BuiltInRegistries", false, loader).getField("ITEM").get(null));
            if (Boolean.TRUE.equals(call(registry, "containsKey", id))) {
                Object item = call(registry, "getValue", id);
                stack = GameAccess.unchecked("new ItemStack", () -> Reflect.create(
                        Class.forName("net.minecraft.world.item.ItemStack", false, loader), item));
            } else {
                once("item " + itemId, "canvas: unknown item '" + itemId + "', skipped");
            }
        } catch (RuntimeException e) {
            once("item " + itemId, "canvas: bad item id '" + itemId + "' (" + e.getMessage() + ")");
        }
        if (stack != null) {
            synchronized (STACKS) {
                STACKS.put(itemId, stack);
            }
        }
        return stack;
    }

    private void once(String key, String line) {
        if (reported.add(key)) {
            ModLoader.log(line);
        }
    }

    private Class<?> game(String name) {
        return GameAccess.unchecked(name, () -> Class.forName(name, false, loader));
    }

    private static int opaque(int color) {
        return (color >>> 24) == 0 ? color | 0xFF000000 : color;
    }

    private static Object call(Object target, String name, Object... args) {
        try {
            return Reflect.call(target, name, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name + " is not available on this game version: " + e, e);
        }
    }

    static Set<String> newReported() {
        return new HashSet<>();
    }
}
