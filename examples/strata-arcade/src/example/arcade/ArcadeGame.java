package example.arcade;

/**
 * The game rules: roll a marble around a square arena with the arrow keys / WASD and collect the gems. Pure and
 * deterministic (no clock, no game, no libstrata): {@link #step} with the same inputs gives the same world.
 * Units are blocks; y is up; {@code UP} rolls toward -z (away from the camera).
 */
public final class ArcadeGame {
    public static final int LEFT = 1, RIGHT = 2, UP = 4, DOWN = 8;
    /** Half the arena side. */
    public static final float HALF = 7f;
    public static final float RADIUS = 0.5f;
    public static final int GEMS = 6;
    static final float ACCEL = 34f, DRAG = 1.6f, MAX_SPEED = 9f, PICKUP = 0.95f;

    public float x, z, vx, vz, time;
    public int score;
    public final float[] gemX = new float[GEMS], gemZ = new float[GEMS];
    /** Orientation of the marble, a row-major 3x3 rotation matrix. */
    public final float[] rot = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    private int seed = 12345;

    public ArcadeGame() {
        for (int i = 0; i < GEMS; i++) {
            respawn(i);
        }
    }

    private float rnd() {
        seed = seed * 1103515245 + 12345;
        return ((seed >>> 8) & 0xFFFF) / 65535f;
    }

    private void respawn(int i) {
        do {
            gemX[i] = (rnd() * 2 - 1) * (HALF - 1);
            gemZ[i] = (rnd() * 2 - 1) * (HALF - 1);
        } while (Math.hypot(gemX[i] - x, gemZ[i] - z) < 2.5);
    }

    /** Advances the world by {@code dt} seconds (0 to 0.1) with the held keys {@code input} (a mask of LEFT, RIGHT, UP, DOWN). */
    public void step(float dt, int input) {
        dt = Math.max(0f, Math.min(0.1f, dt));
        time += dt;
        float ax = ((input & RIGHT) != 0 ? 1 : 0) - ((input & LEFT) != 0 ? 1 : 0);
        float az = ((input & DOWN) != 0 ? 1 : 0) - ((input & UP) != 0 ? 1 : 0);
        float len = (float) Math.hypot(ax, az);
        if (len > 0) {
            vx += ax / len * ACCEL * dt;
            vz += az / len * ACCEL * dt;
        }
        float drag = (float) Math.exp(-DRAG * dt);
        vx *= drag;
        vz *= drag;
        float speed = (float) Math.hypot(vx, vz);
        if (speed > MAX_SPEED) {
            vx *= MAX_SPEED / speed;
            vz *= MAX_SPEED / speed;
            speed = MAX_SPEED;
        }
        x += vx * dt;
        z += vz * dt;
        float lim = HALF - RADIUS;
        if (x > lim) { x = lim; vx = -Math.abs(vx) * 0.5f; }
        if (x < -lim) { x = -lim; vx = Math.abs(vx) * 0.5f; }
        if (z > lim) { z = lim; vz = -Math.abs(vz) * 0.5f; }
        if (z < -lim) { z = -lim; vz = Math.abs(vz) * 0.5f; }
        if (speed > 1e-4f) { // roll: axis = up x velocity, angle = distance / radius
            roll(vz / speed, -vx / speed, speed * dt / RADIUS);
        }
        for (int i = 0; i < GEMS; i++) {
            if (Math.hypot(gemX[i] - x, gemZ[i] - z) < PICKUP) {
                score++;
                respawn(i);
            }
        }
    }

    private void roll(float ax, float az, float angle) {
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle), t = 1 - c; // axis (ax, 0, az), unit
        float[] r = {t * ax * ax + c, -s * az, t * ax * az, s * az, c, -s * ax, t * ax * az, s * ax, t * az * az + c};
        float[] out = new float[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                out[i * 3 + j] = r[i * 3] * rot[j] + r[i * 3 + 1] * rot[3 + j] + r[i * 3 + 2] * rot[6 + j];
            }
        }
        System.arraycopy(out, 0, rot, 0, 9);
    }
}
