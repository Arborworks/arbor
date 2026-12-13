package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.UiLimits;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Textures of {@code Ui.image} nodes drawn from a mod jar (milestone U1c). A PNG becomes a game
 * {@code DynamicTexture} registered as {@code arbor:ui/<hash>} (the hash covers the bytes and the shown size, so the
 * same picture twice shares one texture). Limits: bytes and pixel side (checked on the PNG header before the game
 * decodes anything), images per screen, textures alive for all screens together. A bad, missing or over-budget
 * image is replaced by a magenta checker of the shown size and logged once; nothing here throws into the screen.
 * Textures are counted per screen and released when the screen closes ({@code screen_removed}).
 *
 * <p>Game names (javap on the 26.3 client jar): {@code NativeImage.read(byte[])}, {@code new NativeImage(int, int, boolean)},
 * {@code getWidth/getHeight/getPixel/setPixel/close}; {@code new DynamicTexture(Supplier<String>, NativeImage)};
 * {@code TextureManager.register(Identifier, AbstractTexture)}/{@code release(Identifier)};
 * {@code Identifier.fromNamespaceAndPath}/{@code parse}; {@code ImageWidget.texture(x, y, Identifier, w, h)}.
 */
final class UiImages {
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final String NAMESPACE = "arbor";

    /** Texture keys alive, with the number of screens holding each. */
    private final Map<String, Integer> refs = new HashMap<>();
    private final Set<String> logged = new HashSet<>();

    /** Why {@code png} cannot be shown (null when it can): looks only at the header, never decodes. */
    static String problem(byte[] png) {
        if (png == null || png.length == 0) {
            return "file not found in the mod jar";
        }
        if (png.length > UiLimits.MAX_IMAGE_BYTES) {
            return png.length + " bytes is over the " + UiLimits.MAX_IMAGE_BYTES + " byte limit";
        }
        if (png.length < 33) {
            return "not a PNG (too short)";
        }
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (png[i] != PNG_MAGIC[i]) {
                return "not a PNG (bad signature)";
            }
        }
        if (png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') {
            return "not a PNG (no IHDR)";
        }
        long w = readInt(png, 16);
        long h = readInt(png, 20);
        if (w < 1 || h < 1 || w > UiLimits.MAX_IMAGE_SIDE || h > UiLimits.MAX_IMAGE_SIDE) {
            return w + "x" + h + " pixels is over the " + UiLimits.MAX_IMAGE_SIDE + "x" + UiLimits.MAX_IMAGE_SIDE + " limit";
        }
        return null;
    }

    private static long readInt(byte[] b, int at) {
        return ((b[at] & 0xFFL) << 24) | ((b[at + 1] & 0xFFL) << 16) | ((b[at + 2] & 0xFFL) << 8) | (b[at + 3] & 0xFFL);
    }

    /** The texture key (and id path) of {@code png} shown {@code w} by {@code h}. */
    static String key(byte[] png, int w, int h) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(png);
            sha.update((w + "x" + h).getBytes(StandardCharsets.US_ASCII));
            StringBuilder out = new StringBuilder();
            byte[] d = sha.digest();
            for (int i = 0; i < 8; i++) {
                out.append(String.format("%02x", d[i]));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Textures alive now (for the log and tests). */
    synchronized int live() {
        return refs.size();
    }

    /**
     * The id of a texture for {@code png} shown {@code w} by {@code h}, registered now if needed and held by
     * {@code held} (the screen's set of keys). Never throws: any problem gives the placeholder.
     */
    synchronized String acquire(Object screen, Set<String> held, String name, byte[] png, int w, int h) {
        String problem = problem(png);
        String key = problem == null ? key(png, w, h) : "placeholder-" + w + "x" + h;
        boolean placeholder = problem != null;
        if (!placeholder && !held.contains(key)) {
            if (held.size() >= UiLimits.MAX_IMAGES_PER_SCREEN) {
                problem = "more than " + UiLimits.MAX_IMAGES_PER_SCREEN + " images on this screen";
            } else if (!refs.containsKey(key) && refs.size() >= UiLimits.MAX_IMAGES_TOTAL) {
                problem = UiLimits.MAX_IMAGES_TOTAL + " arbor image textures are already alive";
            }
            if (problem != null) {
                key = "placeholder-" + w + "x" + h;
                placeholder = true;
            }
        }
        if (logged.size() > 256) {
            logged.clear();   // bounded: at worst a message is logged again
        }
        if (problem != null && logged.add(name + ":" + problem)) {
            ModLoader.log("UI image " + name + " not shown: " + problem + " (magenta placeholder used)");
        }
        String id = NAMESPACE + ":ui/" + key;
        if (held.contains(key)) {
            return id;
        }
        boolean ready = refs.containsKey(key);
        if (!ready) {
            try {
                register(screen, id, placeholder ? null : png, w, h);
                ready = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                if (logged.add(name + ":decode")) {
                    ModLoader.log("UI image " + name + " could not be decoded: " + e + " (magenta placeholder used)");
                }
                key = "placeholder-" + w + "x" + h;
                id = NAMESPACE + ":ui/" + key;
                if (held.contains(key)) {
                    return id;
                }
                ready = refs.containsKey(key);
                if (!ready && !placeholder) {
                    try {
                        register(screen, id, null, w, h);
                        ready = true;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e2) {
                        ModLoader.log("UI image placeholder failed: " + e2);
                    }
                }
            }
        }
        if (ready) {   // nothing registered means nothing to hold or release
            refs.merge(key, 1, Integer::sum);
            held.add(key);
        }
        return id;
    }

    private void register(Object screen, String id, byte[] png, int w, int h) throws ReflectiveOperationException {
        Class<?> imageType = Reflect.gameClass(screen, "com.mojang.blaze3d.platform.NativeImage");
        Object shown = png == null ? checker(imageType, w, h) : scaled(imageType, Reflect.call(imageType, "read", png), w, h);
        try {
            Class<?> textureType = Reflect.gameClass(screen, "net.minecraft.client.renderer.texture.DynamicTexture");
            java.util.function.Supplier<String> label = () -> id;
            Object texture = Reflect.create(textureType, label, shown);
            try {
                Object manager = Reflect.call(Facades.field(screen, "minecraft"), "getTextureManager");
                Class<?> identifier = Reflect.gameClass(screen, "net.minecraft.resources.Identifier");
                Reflect.call(manager, "register", Reflect.call(identifier, "parse", id), texture);
            } catch (ReflectiveOperationException | RuntimeException e) {
                closeQuietly(texture);
                throw e;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            closeQuietly(shown);   // harmless when the texture already closed it
            throw e;
        }
    }

    private static void closeQuietly(Object closeable) {
        try {
            Reflect.call(closeable, "close");
        } catch (ReflectiveOperationException | RuntimeException e) {
            // best effort
        }
    }

    /**
     * {@code source} resampled (nearest neighbour) to {@code w} by {@code h}; closes {@code source}. The pixel methods
     * are resolved once as method handles, so the loop is reflection-free in the hot path. Worst case is the display
     * limit of 1024 x 1024 = about 1.05 million (get + set) handle calls, a few tens of milliseconds, once per texture
     * (textures are shared by hash and kept until the screen closes).
     */
    private static Object scaled(Class<?> imageType, Object source, int w, int h) throws ReflectiveOperationException {
        try {
            int sw = (Integer) Reflect.call(source, "getWidth");
            int sh = (Integer) Reflect.call(source, "getHeight");
            if (sw == w && sh == h) {
                return source;
            }
            var lookup = java.lang.invoke.MethodHandles.publicLookup();
            var get = lookup.unreflect(imageType.getMethod("getPixel", int.class, int.class));
            var set = lookup.unreflect(imageType.getMethod("setPixel", int.class, int.class, int.class));
            Object out = Reflect.create(imageType, w, h, true);
            try {
                for (int y = 0; y < h; y++) {
                    int sy = Math.min(sh - 1, y * sh / h);
                    for (int x = 0; x < w; x++) {
                        int p = (int) get.invoke(source, Math.min(sw - 1, x * sw / w), sy);
                        set.invoke(out, x, y, p);
                    }
                }
            } catch (Throwable t) {
                closeQuietly(out);
                throw t;
            }
            closeQuietly(source);
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            closeQuietly(source);
            throw e;
        } catch (Throwable t) {
            closeQuietly(source);
            throw new IllegalStateException(t);
        }
    }

    /** A magenta and black checker of 8-pixel squares, the look of a missing texture. */
    private static Object checker(Class<?> imageType, int w, int h) throws ReflectiveOperationException {
        Object out = Reflect.create(imageType, w, h, false);
        try {
            var set = java.lang.invoke.MethodHandles.publicLookup().unreflect(imageType.getMethod("setPixel", int.class, int.class, int.class));
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    set.invoke(out, x, y, ((x / 8 + y / 8) & 1) == 0 ? 0xFFFF00FF : 0xFF000000);
                }
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            closeQuietly(out);
            throw e;
        } catch (Throwable t) {
            closeQuietly(out);
            throw new IllegalStateException(t);
        }
    }

    /** Lets go of the textures {@code held} by a closing screen; returns how many textures were released. */
    synchronized int release(Object screen, Set<String> held) {
        int released = 0;
        for (String key : held) {
            Integer n = refs.get(key);
            if (n == null) {
                continue;
            }
            if (n > 1) {
                refs.put(key, n - 1);
                continue;
            }
            refs.remove(key);
            try {
                Object manager = Reflect.call(Facades.field(screen, "minecraft"), "getTextureManager");
                Class<?> identifier = Reflect.gameClass(screen, "net.minecraft.resources.Identifier");
                Reflect.call(manager, "release", Reflect.call(identifier, "parse", NAMESPACE + ":ui/" + key));
                released++;
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("UI image texture " + key + " could not be released: " + e);
            }
        }
        held.clear();
        return released;
    }
}
