package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.LiveImage;
import dev.danielstephenson.arbor.api.LiveImageLimits;

/** Offline checks of the live image limits, the update rate limiter and the handle bookkeeping (no game). */
final class LiveImageChecks {
    private LiveImageChecks() {}

    static void run() {
        LiveImageLimits.check("game", 256, 256, 0);
        check(rejects(() -> LiveImageLimits.check("game", 513, 10, 0)), "a side over 512 is rejected");
        check(rejects(() -> LiveImageLimits.check("game", 0, 10, 0)), "a zero side is rejected");
        check(rejects(() -> LiveImageLimits.check("Bad Name", 10, 10, 0)), "a bad name is rejected");
        check(rejects(() -> LiveImageLimits.check(null, 10, 10, 0)), "a null name is rejected");
        check(rejects(() -> LiveImageLimits.check("x", 10, 10, LiveImageLimits.MAX_OPEN)), "too many open images are rejected");
        check(rejects(() -> LiveImageLimits.checkPixels(4, 4, 63)), "a short pixel array is rejected");
        LiveImageLimits.checkPixels(4, 4, 64);

        var limiter = new LiveImageLimits.RateLimiter();
        long t = 1_000_000L;
        int accepted = 0;
        for (int i = 0; i < 1000; i++) { // 1000 attempts over one second (1 ms apart)
            if (limiter.tryAcquire(t + i * 1_000_000L)) {
                accepted++;
            }
        }
        check(accepted >= 30 && accepted <= 32, "about 30 updates a second pass the limiter: " + accepted);
        var steady = new LiveImageLimits.RateLimiter();
        int steadyOk = 0;
        for (int i = 0; i < 90; i++) { // a steady 30 fps producer
            if (steady.tryAcquire(i * (1_000_000_000L / 30))) {
                steadyOk++;
            }
        }
        check(steadyOk == 90, "a steady 30 fps producer is never dropped: " + steadyOk);

        LiveImage a = LiveImages.create("check-a", 8, 8);
        check(a.textureId().equals("arbor:live/check-a") && a.width() == 8, "the handle reports id and size");
        check(rejects(() -> LiveImages.create("check-a", 8, 8)), "a duplicate name is rejected");
        check(rejects(() -> a.update(new byte[10])), "a wrong-size update is rejected");
        check(a.update(new byte[8 * 8 * 4]), "the first update is accepted");
        check(!a.update(new byte[8 * 8 * 4]), "an immediate second update is dropped by the rate limit");
        java.util.List<LiveImage> more = new java.util.ArrayList<>();
        for (int i = 1; i < LiveImageLimits.MAX_OPEN; i++) {
            more.add(LiveImages.create("check-" + i, 8, 8));
        }
        check(rejects(() -> LiveImages.create("check-over", 8, 8)), "the 9th open image is rejected");
        more.forEach(LiveImage::close);
        a.close();
        a.close();
        check(!a.update(new byte[8 * 8 * 4]), "a closed image drops updates");
        LiveImages.create("check-a", 8, 8).close();
        System.out.println("LiveImageChecks: PASS");
    }

    private static boolean rejects(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("LiveImageChecks: " + what);
        }
    }
}
