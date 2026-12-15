package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModelPart;

/**
 * The transformation of one model part, in plain doubles so it can be checked without the game. A part sits with its
 * centre at {@code offset}, is scaled, then turned about that centre; the whole model is then turned by the yaw about
 * the origin (game yaw: a positive yaw turns clockwise seen from above, so the model's rotation about +Y is {@code -yaw}).
 * Display entities draw {@code translation + leftRotation * scale * (block corner or item centre)}, so a block (whose
 * local origin is a corner) needs its translation moved by the rotated, scaled half block.
 */
final class ModelMath {
    private ModelMath() {}

    /** {@code {tx, ty, tz, qx, qy, qz, qw, sx, sy, sz}} for the part under the model yaw. */
    static float[] transform(float yawDegrees, ModelPart p) {
        double[] model = axis(1, -yawDegrees);
        double[] own = mul(axis(1, p.ry()), mul(axis(0, p.rx()), axis(2, p.rz())));
        double[] q = mul(model, own);
        double[] centre = p.kind() == ModelPart.Kind.BLOCK
                ? new double[] {0.5 * p.sx(), 0.5 * p.sy(), 0.5 * p.sz()} : new double[3];
        double[] c = rotate(q, centre);
        double[] o = rotate(model, new double[] {p.x(), p.y(), p.z()});
        return new float[] {(float) (o[0] - c[0]), (float) (o[1] - c[1]), (float) (o[2] - c[2]),
                (float) q[0], (float) q[1], (float) q[2], (float) q[3], p.sx(), p.sy(), p.sz()};
    }

    /** A quaternion {@code {x, y, z, w}} for a right-handed turn about axis 0 (x), 1 (y) or 2 (z). */
    static double[] axis(int axis, double degrees) {
        double h = Math.toRadians(degrees) / 2;
        double[] q = new double[] {0, 0, 0, Math.cos(h)};
        q[axis] = Math.sin(h);
        return q;
    }

    /** Hamilton product a * b (b is applied first). */
    static double[] mul(double[] a, double[] b) {
        return new double[] {
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    static double[] rotate(double[] q, double[] v) {
        double[] p = mul(mul(q, new double[] {v[0], v[1], v[2], 0}), new double[] {-q[0], -q[1], -q[2], q[3]});
        return new double[] {p[0], p[1], p[2]};
    }
}
