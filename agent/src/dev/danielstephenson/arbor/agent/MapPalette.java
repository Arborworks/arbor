package dev.danielstephenson.arbor.agent;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns ARGB pixels into the game's map colour bytes. Pure code: no game types. The base colours (one RGB per
 * colour id, id 0 = transparent) are given by the caller; the agent reads them from the game's own colour table at
 * run time, the unit test carries a copy of the 26.3 table (read with javap).
 *
 * <p>A map byte is {@code id * 4 + shade}; the shade multiplies each channel by 180 (shade 0), 220 (1), 255 (2) or
 * 135 (3), divided by 255 with integer division (the game's own scaling, read with javap). Bytes 0 to 3 are all
 * transparent. A pixel whose alpha is below {@link #OPAQUE_FROM} becomes byte 0; any other pixel becomes the closest
 * of the 244 opaque colours (squared distance, red and blue weighted by the mean red, which tracks the eye better
 * than a plain sum). Results for a repeated colour are remembered for the one image.
 */
final class MapPalette {
    /** Pixels with alpha below this are left transparent. */
    static final int OPAQUE_FROM = 128;
    /** Shade multipliers by shade id (read from {@code MapColor$Brightness}: LOW, NORMAL, HIGH, LOWEST). */
    static final int[] SHADE = {180, 220, 255, 135};
    static final int SIDE = 128;
    static final int PIXELS = SIDE * SIDE;
    /** The game's colour table has at most 64 slots (26.3 fills ids 0 to 61; id 0 is transparent). */
    static final int SLOTS = 64;

    private final int[] candidateRgb;
    private final byte[] candidateByte;
    private final int candidates;

    /** @param base RGB values (alpha ignored) by colour id, at most {@code SLOTS}; id 0 (transparent) is skipped */
    MapPalette(int[] base) {
        if (base == null || base.length < 2 || base.length > SLOTS) {
            throw new IllegalArgumentException("a colour table has 2 to " + SLOTS + " entries");
        }
        candidateRgb = new int[(base.length - 1) * 4];
        candidateByte = new byte[candidateRgb.length];
        int n = 0;
        for (int id = 1; id < base.length; id++) {
            for (int shade = 0; shade < 4; shade++) {
                candidateRgb[n] = scale(base[id], SHADE[shade]);
                candidateByte[n] = (byte) (id * 4 + shade);
                n++;
            }
        }
        candidates = n;
    }

    /** The RGB the game shows for a colour id and shade. */
    static int scale(int rgb, int multiplier) {
        int r = Math.clamp((long) ((rgb >> 16) & 0xFF) * multiplier / 255, 0, 255);
        int g = Math.clamp((long) ((rgb >> 8) & 0xFF) * multiplier / 255, 0, 255);
        int b = Math.clamp((long) (rgb & 0xFF) * multiplier / 255, 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    /** The map byte for one ARGB pixel. */
    byte nearest(int argb, Map<Integer, Byte> memo) {
        if ((argb >>> 24) < OPAQUE_FROM) {
            return 0;
        }
        int rgb = argb & 0xFFFFFF;
        Byte known = memo.get(rgb);
        if (known != null) {
            return known;
        }
        long best = Long.MAX_VALUE;
        byte bestByte = 0;
        for (int i = 0; i < candidates; i++) {
            long d = distance(rgb, candidateRgb[i]);
            if (d < best) {
                best = d;
                bestByte = candidateByte[i];
            }
        }
        memo.put(rgb, bestByte);
        return bestByte;
    }

    /** All 16384 pixels (row by row, left to right, top to bottom) as map bytes; throws for a wrong length. */
    byte[] convert(int[] argb) {
        if (argb == null || argb.length != PIXELS) {
            throw new IllegalArgumentException("a map image has exactly " + PIXELS + " pixels (128 x 128), got "
                    + (argb == null ? "null" : String.valueOf(argb.length)));
        }
        Map<Integer, Byte> memo = new HashMap<>();
        byte[] out = new byte[PIXELS];
        for (int i = 0; i < PIXELS; i++) {
            out[i] = nearest(argb[i], memo);
        }
        return out;
    }

    /** The RGB the game draws for a map byte (0 for the transparent bytes 0 to 3 and for ids outside the table). */
    int rgbOf(byte mapByte) {
        for (int i = 0; i < candidates; i++) {
            if (candidateByte[i] == mapByte) {
                return candidateRgb[i];
            }
        }
        return 0;
    }

    private static long distance(int a, int b) {
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;
        int br = (b >> 16) & 0xFF;
        int bg = (b >> 8) & 0xFF;
        int bb = b & 0xFF;
        long meanRed = (ar + br) / 2;
        long dr = ar - br;
        long dg = ag - bg;
        long db = ab - bb;
        return (((512 + meanRed) * dr * dr) >> 8) + 4 * dg * dg + (((767 - meanRed) * db * db) >> 8);
    }
}
