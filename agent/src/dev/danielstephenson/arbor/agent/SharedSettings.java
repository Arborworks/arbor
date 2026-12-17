package dev.danielstephenson.arbor.agent;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The wire form of the shared config values (channel {@code arbor/settings}, server to client), in the same
 * style as the {@code arbor/modset} message (docs/mod-set-sync.md): UTF-8 lines, single spaces, a header line
 * {@code arbor-settings 1}, then one {@code set <mod> <key> <S|R> <value>} line per value ({@code R}: needs a
 * restart; key and value percent-encoded so they hold no spaces). Unknown record kinds are ignored. Pure
 * (no game types). A bad line is skipped, so a newer server cannot break an older client; limits keep a hostile
 * server from sending a flood.
 */
final class SharedSettings {
    static final int MAX_ENTRIES = 256;
    static final int MAX_VALUE = 1024;
    static final int MAX_BYTES = 65536;

    record Entry(String mod, String key, String value, boolean needsRestart) {}

    private SharedSettings() {}

    private static boolean plain(String s) {
        return s != null && !s.isEmpty() && s.length() <= 128 && clean(s, false);
    }

    /** No control characters and no section sign: the Mods screens show the server's values, which must not restyle or forge lines. */
    static boolean clean(String s, boolean allowLineBreaks) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (allowLineBreaks && (c == '\n' || c == '\t')) {
                continue; // a value may be several lines (an existing, tested shape)
            }
            if (c < 0x20 || c == 0x7f || c == '\u00a7') {
                return false;
            }
        }
        return true;
    }

    private static String esc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    static String encode(List<Entry> entries) {
        StringBuilder out = new StringBuilder("arbor-settings 1\n");
        int n = 0;
        for (Entry e : entries) {
            if (n >= MAX_ENTRIES || !plain(e.mod()) || !plain(e.key()) || e.value().length() > MAX_VALUE) {
                continue;
            }
            out.append("set ").append(esc(e.mod())).append(' ').append(esc(e.key())).append(' ')
                    .append(e.needsRestart() ? 'R' : 'S').append(' ').append(esc(e.value())).append('\n');
            n++;
        }
        return out.toString();
    }

    static List<Entry> decode(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null || text.length() > MAX_BYTES || !text.startsWith("arbor-settings 1\n")) {
            return out;
        }
        for (String line : text.split("\n")) {
            String[] p = line.split(" ", -1);
            if (p.length < 5 || !p[0].equals("set") || !(p[3].equals("R") || p[3].equals("S")) || p[4].length() > MAX_VALUE * 3) {
                continue;
            }
            try {
                String mod = URLDecoder.decode(p[1], StandardCharsets.UTF_8);
                String key = URLDecoder.decode(p[2], StandardCharsets.UTF_8);
                String value = URLDecoder.decode(p[4], StandardCharsets.UTF_8);
                if (plain(mod) && plain(key) && value.length() <= MAX_VALUE && clean(value, true) && out.size() < MAX_ENTRIES) {
                    out.add(new Entry(mod, key, value, p[3].equals("R")));
                }
            } catch (IllegalArgumentException e) {
                // a bad escape: skip the line
            }
        }
        return out;
    }
}
