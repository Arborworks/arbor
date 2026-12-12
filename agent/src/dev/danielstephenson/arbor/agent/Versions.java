package dev.danielstephenson.arbor.agent;

/** Dotted numeric versions ("1.2.10"); a suffix after '-' or '+' ("-beta") is ignored; missing parts are 0. */
final class Versions {
    /** The arbor API version this agent implements. */
    static final String ARBOR = "0.4.1-SNAPSHOT";

    private Versions() {}

    static boolean valid(String v) {
        return v != null && v.matches("[0-9]+(\\.[0-9]+)*([-+][0-9A-Za-z.+-]*)?");
    }

    /** Negative, zero or positive like {@link Comparable}; unparsable parts count as 0. */
    static int compare(String a, String b) {
        String[] x = core(a).split("\\.");
        String[] y = core(b).split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int c = Long.compare(part(x, i), part(y, i));
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static String core(String v) {
        int cut = v.length();
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) == '-' || v.charAt(i) == '+') {
                cut = i;
                break;
            }
        }
        return v.substring(0, cut);
    }

    private static long part(String[] parts, int i) {
        if (i >= parts.length) {
            return 0;
        }
        try {
            return Long.parseLong(parts[i].trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
