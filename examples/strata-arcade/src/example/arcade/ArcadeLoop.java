package example.arcade;

import dev.danielstephenson.arbor.api.LiveImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * The dedicated Strata thread: owns the engine for life, steps the game and renders at about 29 frames a second while
 * the screen keeps calling {@link #touch}, and hands each frame to a {@link LiveImage}. Input arrives as a volatile
 * key mask. When the screen stops touching it the loop idles (the engine stays; it is cheap to keep and costly to rebuild).
 */
final class ArcadeLoop implements Runnable {
    static final int SIZE = 256;
    private static final long PERIOD_NANOS = 34_000_000L;
    private static final long IDLE_AFTER_NANOS = 1_500_000_000L;

    private final Path library;
    private final LiveImage image;
    private final Consumer<String> log;
    private volatile int input;
    private volatile long lastTouch = System.nanoTime();
    private volatile boolean stop;
    private volatile String status = "starting Strata...";
    private volatile int score;
    private volatile long frames;

    ArcadeLoop(Path library, LiveImage image, Consumer<String> log) {
        this.library = library;
        this.image = image;
        this.log = log;
    }

    /** The configured libstrata: -Dstrata.lib=PATH, else the STRATA_LIB environment variable; null when neither names a file. */
    static Path configuredLibrary() {
        String p = System.getProperty("strata.lib", System.getenv("STRATA_LIB"));
        if (p == null || p.isBlank()) {
            return null;
        }
        Path path = Path.of(p);
        return Files.isRegularFile(path) ? path : null;
    }

    void setInput(int mask) { input = mask; }
    void touch() { lastTouch = System.nanoTime(); }
    void stop() { stop = true; }
    String status() { return status; }
    int score() { return score; }
    long frames() { return frames; }
    boolean running() { return status.isEmpty(); }

    @Override public void run() {
        ArcadeGame game = new ArcadeGame();
        try (StrataRenderer strata = new StrataRenderer(library, SIZE)) {
            status = "";
            log.accept("strata-arcade: engine up (" + SIZE + "x" + SIZE + ", " + library + ")");
            long prev = System.nanoTime(), next = prev;
            while (!stop) {
                long now = System.nanoTime();
                if (now - lastTouch > IDLE_AFTER_NANOS) {
                    Thread.sleep(100);
                    prev = next = System.nanoTime();
                    continue;
                }
                game.step((now - prev) / 1e9f, input);
                prev = now;
                image.update(strata.render(game));
                score = game.score;
                if (++frames == 1) {
                    log.accept("strata-arcade: first frame rendered");
                }
                next += PERIOD_NANOS;
                long wait = next - System.nanoTime();
                if (wait > 0) {
                    Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                } else {
                    next = System.nanoTime();
                }
            }
        } catch (Throwable t) {
            status = "Strata failed: " + t;
            log.accept("strata-arcade: " + status);
        }
    }
}
