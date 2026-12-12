package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.UiCanvas;
import java.util.HashMap;
import java.util.HashSet;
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
    private static final Map<String, Object> STACKS = new HashMap<>();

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

    /** Runs {@code draw} with the origin moved to {@code x, y} (the pose stack is restored afterwards). */
    void translated(int x, int y, Runnable draw) {
        Object pose = call(extractor, "pose");
        call(pose, "pushMatrix");
        try {
            call(pose, "translate", (float) x, (float) y);
            draw.run();
        } finally {
            call(pose, "popMatrix");
        }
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
            if (STACKS.containsKey(itemId)) {
                return STACKS.get(itemId);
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
        synchronized (STACKS) {
            STACKS.put(itemId, stack);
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
