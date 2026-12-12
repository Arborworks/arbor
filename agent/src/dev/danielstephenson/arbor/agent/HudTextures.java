package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.HudCanvas;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The dynamic textures behind {@code HudCanvas.image}: one per (mod, slot), created on first use, reused while
 * the size stays the same, uploaded only when the pixels change. Kept apart from everything else so it can be
 * reconciled with the image support of server screens later. Used on the render thread only.
 *
 * <p>Game names (javap, 26.3): {@code DynamicTexture(Supplier<String>, int, int, boolean)},
 * {@code DynamicTexture.getPixels()} ({@code NativeImage}), {@code NativeImage.setPixel(int, int, int ARGB)},
 * {@code DynamicTexture.upload()}, {@code close()}, {@code Minecraft.getTextureManager()},
 * {@code TextureManager.register(Identifier, AbstractTexture)} and {@code release(Identifier)},
 * {@code Identifier.fromNamespaceAndPath}.
 */
final class HudTextures {
    private static final class Slot {
        Object texture;
        Object id;
        int width;
        int height;
        int[] pixels;
        int uploads;
    }

    private final Supplier<Object> minecraft;
    private final Map<String, Slot> slots = new HashMap<>();
    private int created;
    private int uploads;

    HudTextures(Supplier<Object> minecraft) {
        this.minecraft = minecraft;
    }

    /** Throws {@link IllegalArgumentException} for anything {@code HudCanvas.image} does not accept. */
    static void validate(int slot, int[] argb, int width, int height, int scale) {
        if (slot < 0 || slot >= HudCanvas.MAX_IMAGE_SLOTS) {
            throw new IllegalArgumentException("image slot must be 0 to " + (HudCanvas.MAX_IMAGE_SLOTS - 1) + ": " + slot);
        }
        if (argb == null) {
            throw new IllegalArgumentException("image pixels are null");
        }
        if (width < 1 || height < 1 || width > HudCanvas.MAX_IMAGE_SIDE || height > HudCanvas.MAX_IMAGE_SIDE) {
            throw new IllegalArgumentException("image size must be 1 to " + HudCanvas.MAX_IMAGE_SIDE + " per side: "
                    + width + "x" + height);
        }
        if (argb.length < width * height) {
            throw new IllegalArgumentException("image needs " + (width * height) + " pixels, got " + argb.length);
        }
        if (scale < 1 || scale > HudCanvas.MAX_IMAGE_SCALE) {
            throw new IllegalArgumentException("image scale must be 1 to " + HudCanvas.MAX_IMAGE_SCALE + ": " + scale);
        }
    }

    /** Whether a slot with these old pixels needs an upload for the new ones (pure, for tests). */
    static boolean needsUpload(int[] old, int oldWidth, int oldHeight, int[] argb, int width, int height) {
        return old == null || oldWidth != width || oldHeight != height
                || !Arrays.equals(old, 0, width * height, argb, 0, width * height);
    }

    /** Textures created / uploads done so far (for logs and tests). */
    int created() { return created; }
    int uploads() { return uploads; }

    /** The game {@code Identifier} of the texture holding these pixels, creating and uploading as needed. */
    Object prepare(String mod, int slotNo, int[] argb, int width, int height) {
        String key = mod + "#" + slotNo;
        Slot s = slots.computeIfAbsent(key, k -> new Slot());
        Object mc = minecraft.get();
        if (mc == null) {
            throw new IllegalStateException("the client has not started yet");
        }
        try {
            if (s.texture == null || s.width != width || s.height != height) {
                release(mc, s);
                create(mc, s, mod, slotNo, width, height);
            }
            if (needsUpload(s.pixels, s.width, s.height, argb, width, height)) {
                Object image = Reflect.call(s.texture, "getPixels");
                java.lang.reflect.Method setPixel = image.getClass().getMethod("setPixel", int.class, int.class, int.class);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        setPixel.invoke(image, x, y, argb[y * width + x]);
                    }
                }
                Reflect.call(s.texture, "upload");
                s.pixels = Arrays.copyOf(argb, width * height);
                s.uploads++;
                uploads++;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("HUD image unavailable on this game version: " + e, e);
        }
        return s.id;
    }

    private void create(Object mc, Slot s, String mod, int slotNo, int width, int height) throws ReflectiveOperationException {
        String name = "hud/" + mod.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_") + "/" + slotNo;
        Class<?> textureClass = Reflect.gameClass(mc, "net.minecraft.client.renderer.texture.DynamicTexture");
        Supplier<String> label = () -> "arbor " + name;
        Object texture = textureClass.getConstructor(Supplier.class, int.class, int.class, boolean.class)
                .newInstance(label, width, height, false);
        Object id = Reflect.call(Reflect.gameClass(mc, "net.minecraft.resources.Identifier"), "fromNamespaceAndPath", "arbor", name);
        Reflect.call(Reflect.call(mc, "getTextureManager"), "register", id, texture);
        s.texture = texture;
        s.id = id;
        s.width = width;
        s.height = height;
        s.pixels = null;
        created++;
    }

    private void release(Object mc, Slot s) throws ReflectiveOperationException {
        if (s.texture != null) {
            Reflect.call(Reflect.call(mc, "getTextureManager"), "release", s.id);
            s.texture = null;
            s.id = null;
        }
    }
}
