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
    /** Mods whose textures are to be released on the next render-thread visit (queued from any thread). */
    private final java.util.Queue<String> releaseQueue = new java.util.concurrent.ConcurrentLinkedQueue<>();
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

    /** Queues the release of one mod's textures (a mod that failed or went away); safe from any thread. */
    void releaseModLater(String mod) {
        releaseQueue.add(mod);
    }

    /** Renders the queued releases; call on the render thread (each frame, before the HUD callbacks). */
    void drain() {
        for (String mod = releaseQueue.poll(); mod != null; mod = releaseQueue.poll()) {
            releaseMod(mod);
        }
    }

    /** Releases every texture of this mod (render thread). A later image call makes them again. */
    void releaseMod(String mod) {
        releaseMatching(mod + "#");
    }

    /** Releases every texture (render thread): back on the title screen, no mod keeps a GPU texture. */
    void releaseAll() {
        releaseQueue.clear();
        releaseMatching("");
    }

    private void releaseMatching(String prefix) {
        Object mc = minecraft.get();
        java.util.Iterator<Map.Entry<String, Slot>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Slot> e = it.next();
            if (e.getKey().startsWith(prefix)) {
                try {
                    if (mc != null) {
                        release(mc, e.getValue());
                    }
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    ModLoader.log("hud images: could not release " + e.getKey() + ": " + ex);
                }
                it.remove();
            }
        }
    }

    /** Number of live slots (for tests). */
    int slotCount() { return slots.size(); }

    /** The texture name of a (mod, slot): sanitized id plus a short hash of the raw id, so "A b" and "a_b" differ. */
    static String textureName(String mod, int slotNo) {
        String clean = mod.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        return "hud/" + clean + "-" + String.format("%08x", mod.hashCode()) + "/" + slotNo;
    }

    /** Textures created / uploads done so far (for logs and tests). */
    int created() { return created; }
    int uploads() { return uploads; }

    /** The game {@code Identifier} of the texture holding these pixels, creating and uploading as needed. */
    Object prepare(String mod, int slotNo, int[] argb, int width, int height) {
        drain();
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
        String name = textureName(mod, slotNo);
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
