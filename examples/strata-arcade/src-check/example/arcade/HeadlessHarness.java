package example.arcade;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Runs the game headless through libstrata for N frames with scripted input and writes a strip of frames as a PNG
 * (proof it renders and reacts to input). Args: output folder [frames=90]. Needs -Dstrata.lib / STRATA_LIB.
 */
public final class HeadlessHarness {
    public static void main(String[] args) throws Throwable {
        Path out = Path.of(args[0]);
        int frames = args.length > 1 ? Integer.parseInt(args[1]) : 90;
        Path lib = ArcadeLoop.configuredLibrary();
        if (lib == null) {
            throw new IllegalStateException("set -Dstrata.lib=/path/libstrata.so or STRATA_LIB");
        }
        Files.createDirectories(out);
        ArcadeGame game = new ArcadeGame();
        int cols = 6, size = ArcadeLoop.SIZE;
        BufferedImage strip = new BufferedImage(cols * size, size, BufferedImage.TYPE_INT_ARGB);
        long total = 0;
        try (StrataRenderer strata = new StrataRenderer(lib, size)) {
            for (int f = 0; f < frames; f++) {
                // script: right, then up, then left+down, then idle
                int phase = f * 4 / frames;
                int input = switch (phase) { case 0 -> ArcadeGame.RIGHT; case 1 -> ArcadeGame.UP | ArcadeGame.RIGHT; case 2 -> ArcadeGame.LEFT | ArcadeGame.DOWN; default -> 0; };
                game.step(1f / 30, input);
                long t0 = System.nanoTime();
                byte[] px = strata.render(game);
                total += System.nanoTime() - t0;
                if (f % Math.max(1, frames / cols) == 0 && f / Math.max(1, frames / cols) < cols) {
                    int col = f / Math.max(1, frames / cols);
                    for (int y = 0; y < size; y++) {
                        for (int x = 0; x < size; x++) {
                            int o = (y * size + x) * 4;
                            strip.setRGB(col * size + x, y, (px[o + 3] & 255) << 24 | (px[o] & 255) << 16 | (px[o + 1] & 255) << 8 | px[o + 2] & 255);
                        }
                    }
                    System.out.printf("frame %d: input=%d marble=(%.2f, %.2f) score=%d%n", f, input, game.x, game.z, game.score);
                }
            }
        }
        ImageIO.write(strip, "png", out.resolve("strip.png").toFile());
        System.out.printf("rendered %d frames, avg %.2f ms/frame; wrote %s%n", frames, total / 1e6 / frames, out.resolve("strip.png"));
    }
}
