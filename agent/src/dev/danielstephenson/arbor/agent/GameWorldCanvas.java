package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.WorldCanvas;

/**
 * {@link WorldCanvas} over the game's own gizmos ({@code net.minecraft.gizmos.Gizmos}, javap 26.3): static calls that
 * add a shape to the collector the world renderer opened for this frame. Every call counts against the budget; the
 * game class lookups are reflective so the agent does not link against the client jar.
 */
final class GameWorldCanvas implements WorldCanvas {
    private final Object game;
    private final CanvasBudget budget;
    private boolean seeThrough;
    private boolean closed;

    GameWorldCanvas(Object game, CanvasBudget budget) {
        this.game = game;
        this.budget = budget;
    }

    /** Ends the frame: later calls on this canvas (a kept reference) draw nothing. */
    void close() {
        closed = true;
    }

    @Override public void seeThrough(boolean seeThrough) {
        if (closed) {
            return;
        }
        this.seeThrough = seeThrough;
    }

    @Override public void blockOutline(int x, int y, int z, int color) {
        if (closed) {
            return;
        }
        if (!budget.take()) {
            return;
        }
        draw("cuboid", () -> Reflect.call(gizmos(), "cuboid", Reflect.create(cls("net.minecraft.core.BlockPos"), x, y, z),
                style("stroke", WorldShapes.opaque(color), 2.0f)));
    }

    @Override public void box(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        if (closed) {
            return;
        }
        WorldShapes.finite(x1, y1, z1, x2, y2, z2);
        if (!budget.take()) {
            return;
        }
        draw("cuboid", () -> Reflect.call(gizmos(), "cuboid", aabb(x1, y1, z1, x2, y2, z2),
                style("stroke", WorldShapes.opaque(color), 2.0f)));
    }

    @Override public void filledBox(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        if (closed) {
            return;
        }
        WorldShapes.finite(x1, y1, z1, x2, y2, z2);
        if (!budget.take()) {
            return;
        }
        draw("cuboid", () -> Reflect.call(gizmos(), "cuboid", aabb(x1, y1, z1, x2, y2, z2),
                style("fill", color)));
    }

    @Override public void line(double x1, double y1, double z1, double x2, double y2, double z2, int color, float width) {
        if (closed) {
            return;
        }
        WorldShapes.finite(x1, y1, z1, x2, y2, z2);
        float w = WorldShapes.width(width);
        if (!budget.take()) {
            return;
        }
        draw("line", () -> Reflect.call(gizmos(), "line", vec(x1, y1, z1), vec(x2, y2, z2), WorldShapes.opaque(color), w));
    }

    @Override public void label(String text, double x, double y, double z, int color, float scale) {
        if (closed) {
            return;
        }
        WorldShapes.finite(x, y, z);
        String t = WorldShapes.label(text);
        float s = WorldShapes.scale(scale);
        if (t.isEmpty() || !budget.take()) {
            return;
        }
        draw("billboardText", () -> {
            Object style = Reflect.call(cls("net.minecraft.gizmos.TextGizmo$Style"), "forColorAndCentered",
                    WorldShapes.opaque(color));
            style = Reflect.call(style, "withScale", s);
            return Reflect.call(gizmos(), "billboardText", t, vec(x, y, z), style);
        });
    }

    private void draw(String what, GameAccess.Call<Object> shape) {
        GameAccess.unchecked("Gizmos." + what, () -> {
            Object props = shape.run();
            if (seeThrough && props != null) {
                Reflect.call(props, "setAlwaysOnTop");
            }
            return null;
        });
    }

    private Class<?> gizmos() throws ClassNotFoundException {
        return cls("net.minecraft.gizmos.Gizmos");
    }

    private Class<?> cls(String name) throws ClassNotFoundException {
        return Reflect.gameClass(game, name);
    }

    private Object style(String kind, int color) throws ReflectiveOperationException {
        return Reflect.call(cls("net.minecraft.gizmos.GizmoStyle"), kind, color);
    }

    private Object style(String kind, int color, float width) throws ReflectiveOperationException {
        return Reflect.call(cls("net.minecraft.gizmos.GizmoStyle"), kind, color, width);
    }

    private Object vec(double x, double y, double z) throws ReflectiveOperationException {
        return Reflect.create(cls("net.minecraft.world.phys.Vec3"), x, y, z);
    }

    private Object aabb(double x1, double y1, double z1, double x2, double y2, double z2) throws ReflectiveOperationException {
        return Reflect.create(cls("net.minecraft.world.phys.AABB"), x1, y1, z1, x2, y2, z2);
    }
}
