package example.arcade;

/** The game rules without libstrata: deterministic, bounded, input moves the marble, gems score. */
public final class ArcadeGameCheck {
    public static void main(String[] args) {
        ArcadeGame a = new ArcadeGame(), b = new ArcadeGame();
        for (int i = 0; i < 600; i++) {
            int in = (i / 40) % 2 == 0 ? ArcadeGame.RIGHT | ArcadeGame.UP : ArcadeGame.LEFT | ArcadeGame.DOWN;
            a.step(1f / 30, in);
            b.step(1f / 30, in);
            check(Math.abs(a.x) <= ArcadeGame.HALF && Math.abs(a.z) <= ArcadeGame.HALF, "marble stays in the arena");
        }
        check(a.x == b.x && a.z == b.z && a.score == b.score, "same inputs give the same world");
        ArcadeGame c = new ArcadeGame();
        for (int i = 0; i < 30; i++) c.step(1f / 30, ArcadeGame.RIGHT);
        check(c.x > 1f && Math.abs(c.z) < 1e-3f, "RIGHT rolls toward +x: " + c.x);
        ArcadeGame d = new ArcadeGame();
        for (int i = 0; i < 30; i++) d.step(1f / 30, ArcadeGame.UP);
        check(d.z < -1f, "UP rolls toward -z: " + d.z);
        ArcadeGame e = new ArcadeGame();
        e.gemX[0] = 0.5f; e.gemZ[0] = 0f;
        e.step(0.02f, 0);
        check(e.score == 1, "touching a gem scores");
        float det = e.rot[0] * (e.rot[4] * e.rot[8] - e.rot[5] * e.rot[7]);
        check(Float.isFinite(det), "rotation stays finite");
        System.out.println("ArcadeGameCheck: PASS (score after 600 steps: " + a.score + ")");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
