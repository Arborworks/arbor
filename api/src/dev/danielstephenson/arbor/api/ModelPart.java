package dev.danielstephenson.arbor.api;

import java.util.regex.Pattern;

/**
 * One piece of a {@link Model}: a block (drawn by a block display) or an item (an item display, vanilla or an
 * Arbor virtual item). Immutable: the {@code at}, {@code scale}, {@code rotation} and {@code context} methods return
 * a changed copy. The piece sits at {@link #x()}, {@link #y()}, {@link #z()} blocks from the model's origin (before
 * the model's yaw turns everything), measured to the <em>centre</em> of the piece; it is scaled by {@code sx, sy, sz}
 * (1 is one block) and then turned about its own centre by {@code rx, ry, rz} degrees (applied in the order Z, X, Y).
 *
 * @since 0.8.0
 */
public record ModelPart(Kind kind, String id, ItemHandle handle, float x, float y, float z,
                        float sx, float sy, float sz, float rx, float ry, float rz, String context) {
    /** What a part draws. */
    public enum Kind { BLOCK, ITEM }

    /** The largest scale on any axis. */
    public static final float MAX_SCALE = 16f;
    /** The largest distance of a part from the model's origin, per axis. */
    public static final float MAX_OFFSET = 256f;

    private static final Pattern STATE = Pattern.compile("[a-z0-9_.-]+(:[a-z0-9_./-]+)?(\\[[a-z0-9_=,]*\\])?");
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+(:[a-z0-9_./-]+)?");

    public ModelPart {
        if (kind == null || id == null) {
            throw new IllegalArgumentException("a model part needs a kind and an id");
        }
        if (!(kind == Kind.BLOCK ? STATE : ITEM_ID).matcher(id).matches() || id.length() > 200) {
            throw new IllegalArgumentException("not a " + kind.name().toLowerCase(java.util.Locale.ROOT) + " id: " + id);
        }
        for (float v : new float[] {x, y, z}) {
            if (!Float.isFinite(v) || Math.abs(v) > MAX_OFFSET) {
                throw new IllegalArgumentException("a part offset must be a finite number within " + MAX_OFFSET + " blocks");
            }
        }
        for (float v : new float[] {sx, sy, sz}) {
            if (!(v > 0f) || v > MAX_SCALE) {
                throw new IllegalArgumentException("a part scale must be above 0 and at most " + MAX_SCALE + ": " + v);
            }
        }
        for (float v : new float[] {rx, ry, rz}) {
            if (!Float.isFinite(v)) {
                throw new IllegalArgumentException("a part rotation must be a finite number of degrees");
            }
        }
        if (context == null || !java.util.Set.of("none", "fixed", "ground", "head", "gui").contains(context)) {
            throw new IllegalArgumentException("item context must be none, fixed, ground, head or gui: " + context);
        }
    }

    /** A block by id with optional properties, e.g. {@code "minecraft:oak_planks"} or {@code "minecraft:oak_log[axis=x]"}. */
    public static ModelPart block(String state) {
        return new ModelPart(Kind.BLOCK, state, null, 0, 0, 0, 1, 1, 1, 0, 0, 0, "fixed");
    }

    /** A vanilla item by id, e.g. {@code "minecraft:diamond_sword"}; shown by an item display in the {@code fixed} context. */
    public static ModelPart item(String itemId) {
        return new ModelPart(Kind.ITEM, itemId, null, 0, 0, 0, 1, 1, 1, 0, 0, 0, "fixed");
    }

    /** An Arbor virtual item, drawn with its stand-in and item model so a vanilla client sees what a held one looks like. */
    public static ModelPart item(ItemHandle item) {
        if (item == null) {
            throw new IllegalArgumentException("item is null");
        }
        return new ModelPart(Kind.ITEM, item.id(), item, 0, 0, 0, 1, 1, 1, 0, 0, 0, "fixed");
    }

    /** The same part with its centre {@code x, y, z} blocks from the model's origin. */
    public ModelPart at(float x, float y, float z) {
        return new ModelPart(kind, id, handle, x, y, z, sx, sy, sz, rx, ry, rz, context);
    }

    /** The same part with the size on each axis (1 is a full block, or a 1x1 item). */
    public ModelPart scale(float sx, float sy, float sz) {
        return new ModelPart(kind, id, handle, x, y, z, sx, sy, sz, rx, ry, rz, context);
    }

    /** The same part scaled equally on every axis. */
    public ModelPart scale(float s) {
        return scale(s, s, s);
    }

    /** The same part turned by {@code rx, ry, rz} degrees about its own centre (order Z, X, Y). */
    public ModelPart rotation(float rx, float ry, float rz) {
        return new ModelPart(kind, id, handle, x, y, z, sx, sy, sz, rx, ry, rz, context);
    }

    /** The same part with how an item is drawn: {@code none}, {@code fixed} (a flat item frame look, the default), {@code ground}, {@code head} or {@code gui}. */
    public ModelPart context(String context) {
        return new ModelPart(kind, id, handle, x, y, z, sx, sy, sz, rx, ry, rz, context);
    }
}
