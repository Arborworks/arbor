package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.LiveImage;
import dev.danielstephenson.arbor.api.LiveImageLimits;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Live images ({@link LiveImage}): one persistent game {@code DynamicTexture} per image, registered as
 * {@code arbor:live/<name>} in the {@code TextureManager}. Mods call {@code update} from any thread (the bytes are copied
 * into a pending buffer); {@link #flush} runs on the render thread (the first draw of a UI screen) and creates, uploads
 * or releases the textures. Game names (javap, 26.3): {@code DynamicTexture(Supplier, int, int, boolean)},
 * {@code getPixels()}, {@code upload()}, {@code NativeImage.setPixelABGR(x, y, abgr)}, {@code Minecraft.getTextureManager()},
 * {@code TextureManager.register(Identifier, AbstractTexture)} / {@code release(Identifier)}.
 */
final class LiveImages {
    private static final List<Image> OPEN = new CopyOnWriteArrayList<>();
    private static volatile Object minecraft;

    private LiveImages() {}

    static void minecraft(Object mc) {
        minecraft = mc;
    }

    static LiveImage create(String name, int width, int height) {
        synchronized (OPEN) {
            LiveImageLimits.check(name, width, height, OPEN.size());
            for (Image i : OPEN) {
                if (i.name.equals(name)) {
                    throw new IllegalArgumentException("live image '" + name + "' is already open");
                }
            }
            Image image = new Image(name, width, height);
            OPEN.add(image);
            return image;
        }
    }

    /** Render thread: uploads pending pixels, creates new textures, releases closed ones. */
    static void flush() {
        Object mc = minecraft;
        if (mc == null || OPEN.isEmpty()) {
            return;
        }
        for (Image image : new ArrayList<>(OPEN)) {
            try {
                image.flush(mc);
            } catch (Throwable e) {
                ModLoader.log("live image " + image.name + " failed: " + e);
                image.closed = true;
                OPEN.remove(image);
                image.release(mc);
            }
        }
    }

    private static final class Image implements LiveImage {
        final String name;
        final int width;
        final int height;
        private final LiveImageLimits.RateLimiter limiter = new LiveImageLimits.RateLimiter();
        private final Object lock = new Object();
        private byte[] pending;
        private volatile boolean closed;
        // render thread only
        private Object texture;
        private Object identifier;
        private MethodHandle setPixel;
        private Object pixels;

        Image(String name, int width, int height) {
            this.name = name;
            this.width = width;
            this.height = height;
        }

        @Override public String textureId() { return "arbor:live/" + name; }
        @Override public int width() { return width; }
        @Override public int height() { return height; }

        @Override public boolean update(byte[] rgba) {
            LiveImageLimits.checkPixels(width, height, rgba.length);
            if (closed || !limiter.tryAcquire(System.nanoTime())) {
                return false;
            }
            synchronized (lock) {
                pending = rgba.clone();
            }
            return true;
        }

        @Override public void close() {
            closed = true;
            synchronized (OPEN) {
                OPEN.remove(this);
            }
            Object mc = minecraft;
            if (mc != null) {
                try {
                    Reflect.call(mc, "execute", (Runnable) () -> release(mc));
                } catch (ReflectiveOperationException e) {
                    ModLoader.log("live image " + name + " close failed: " + e);
                }
            }
        }

        void flush(Object mc) throws Throwable {
            if (closed) {
                return;
            }
            byte[] data;
            synchronized (lock) {
                data = pending;
                pending = null;
            }
            if (texture == null) {
                Class<?> dyn = Reflect.gameClass(mc, "net.minecraft.client.renderer.texture.DynamicTexture");
                java.util.function.Supplier<String> label = () -> "arbor live " + name;
                texture = Reflect.create(dyn, label, width, height, true);
                identifier = Reflect.call(Reflect.gameClass(mc, "net.minecraft.resources.Identifier"), "parse", textureId());
                Reflect.call(Reflect.call(mc, "getTextureManager"), "register", identifier, texture);
                pixels = Reflect.call(texture, "getPixels");
                setPixel = MethodHandles.publicLookup().unreflect(
                        pixels.getClass().getMethod("setPixelABGR", int.class, int.class, int.class));
                ModLoader.log("live image " + name + ": texture " + textureId() + " " + width + "x" + height);
            }
            if (data == null) {
                return;
            }
            for (int y = 0; y < height; y++) {
                int row = y * width * 4;
                for (int x = 0; x < width; x++) {
                    int o = row + x * 4;
                    int abgr = (data[o + 3] & 255) << 24 | (data[o + 2] & 255) << 16 | (data[o + 1] & 255) << 8 | data[o] & 255;
                    setPixel.invoke(pixels, x, y, abgr);
                }
            }
            Reflect.call(texture, "upload");
        }

        void release(Object mc) {
            if (texture != null) {
                try {
                    Reflect.call(Reflect.call(mc, "getTextureManager"), "release", identifier);
                } catch (Exception e) {
                    ModLoader.log("live image " + name + " release failed: " + e);
                }
                texture = null;
            }
        }
    }
}
