package dev.danielstephenson.arbor.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes what must not leave a machine in a support report: the operating-system user name (in paths and on its
 * own), player names, IP addresses (the kind is kept: {@code <lan-ip>}, {@code <ip>}, {@code <ipv6>}), tokens and
 * passwords, e-mail addresses and UUIDs. Loopback addresses and dotted version numbers stay, because they help
 * the reader. Known folders are replaced by a label ({@code <game-dir>}, {@code <home>}). Runs of the same repeated
 * log line collapse into one with "(repeated N more times)".
 *
 * <p>A redactor is cheap and single-use per report: it numbers players in order of first appearance
 * ({@code <player-1>}), so one person stays recognisable within one report. Pure Java, no game classes.
 */
final class Redactor {
    private static final Pattern IPV4 = Pattern.compile("(?<![\\w.-])(?<!(?i:version ))(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?![\\w-]|\\.\\d)");
    private static final Pattern IPV6 = Pattern.compile(
            "(?<![\\w:.])(?:(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}"
                    + "|(?:[0-9a-fA-F]{1,4}:){1,7}:(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,6})?"
                    + "|::(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,6})?)(?![\\w:])");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern UUID = Pattern.compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*");
    private static final Pattern BEARER = Pattern.compile("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern VENDOR_TOKEN = Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|xox[abprs]-[A-Za-z0-9-]{10,}|sk-[A-Za-z0-9]{20,})\\b");
    /** "--accessToken VALUE" and "name=value" / "name: value" for secret-looking names. */
    private static final Pattern FLAG_SECRET = Pattern.compile("(?i)(--?(?:access-?token|session|password|passwd|secret|api-?key))(\\s+|=)(\"[^\"]*\"|\\S+)");
    private static final Pattern NAMED_SECRET = Pattern.compile(
            "(?i)\\b((?:[a-z0-9_.-]*(?:access[_-]?token|auth[_-]?token|token|secret|password|passwd|api[_-]?key|private[_-]?key|authorization|webhook(?:[_-]?url)?|rcon\\.password))[\"']?\\s*[=:]\\s*)(?!Bearer\\b|Basic\\b|<)(\"[^\"]*\"|'[^']*'|[^\\s\",;]+)");
    /** Chat webhooks: the URL itself is the secret (anyone holding it can post). */
    private static final Pattern WEBHOOK_URL = Pattern.compile(
            "(?i)https?://(?:(?:[a-z0-9-]+\\.)?discord(?:app)?\\.com/api/webhooks|hooks\\.slack\\.com/(?:services|workflows|triggers))/[^\\s\"'<>]+");
    /** user:password@ inside a URL. */
    private static final Pattern URL_CREDENTIALS = Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]*://)[^/\\s:@\"']+:[^/\\s@\"']+@");
    private static final Pattern HOME_PATH = Pattern.compile("(?i)((?:[A-Za-z]:[\\\\/]+Users[\\\\/]+)|(?:/home/)|(?:/Users/))([^\\\\/\\s\"':<>|]+)");
    private static final Pattern PLAYER_HINTS = Pattern.compile(
            "Setting user: (\\S+)|--username[ =](\\S+)|\\b([A-Za-z0-9_]{3,16}) (?:joined|left) the game\\b|\\b([A-Za-z0-9_]{3,16})\\[/|UUID of player (\\S+) is");
    private static final Pattern STAMP = Pattern.compile("^(?:\\[\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\]|\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?)\\s*");

    private final Map<String, String> pathLabels = new LinkedHashMap<>();
    private final List<String> userNames = new ArrayList<>();
    private final Map<String, String> players = new LinkedHashMap<>();
    private int replacements;

    /** The OS user name to remove (also on its own); names shorter than 3 characters are ignored (too many false hits). */
    Redactor user(String name) {
        if (name != null && name.length() >= 3 && !userNames.contains(name)) {
            userNames.add(name);
        }
        return this;
    }

    /** Replace this absolute folder (either slash style) by {@code label}, longest folders first. */
    Redactor path(String folder, String label) {
        if (folder != null && folder.length() >= 3) {
            pathLabels.put(folder, label);
        }
        return this;
    }

    /** A player name that must not appear (more are found by themselves in log lines). */
    Redactor player(String name) {
        if (name != null && name.length() >= 3) {
            players.computeIfAbsent(name, n -> "<player-" + (players.size() + 1) + ">");
        }
        return this;
    }

    /** How many things were replaced so far. */
    int replacements() {
        return replacements;
    }

    /** Redacts a whole text (all lines), then collapses repeated lines. */
    String redactText(String text) {
        Matcher m = PLAYER_HINTS.matcher(text);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                if (m.group(g) != null) {
                    player(m.group(g));
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (String line : text.split("\r?\n", -1)) {
            out.add(redactLine(line));
        }
        return collapse(out);
    }

    String redactLine(String line) {
        String s = line;
        List<Map.Entry<String, String>> folders = new ArrayList<>(pathLabels.entrySet());
        folders.sort((a, b) -> b.getKey().length() - a.getKey().length());
        for (Map.Entry<String, String> f : folders) {
            s = replaceFolder(s, f.getKey(), f.getValue());
        }
        s = sub(s, HOME_PATH, m -> m.group(1) + "<user>");
        s = sub(s, WEBHOOK_URL, m -> "<webhook>");
        s = sub(s, URL_CREDENTIALS, m -> m.group(1) + "<removed>@");
        s = sub(s, FLAG_SECRET, m -> m.group(1) + m.group(2) + "<removed>");
        s = sub(s, JWT, m -> "<token>");
        s = sub(s, BEARER, m -> m.group(1) + " <token>");
        s = sub(s, VENDOR_TOKEN, m -> "<token>");
        s = sub(s, NAMED_SECRET, m -> m.group(1) + "<removed>");
        s = sub(s, EMAIL, m -> "<email>");
        s = sub(s, UUID, m -> "<uuid>");
        s = sub(s, IPV6, m -> m.group().equals("::1") || m.group().equals("::") ? m.group() : "<ipv6>");
        s = sub(s, IPV4, m -> ip(m.group()));
        for (String u : userNames) {
            s = sub(s, Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(u) + "(?![A-Za-z0-9])"), m -> "<user>");
        }
        for (Map.Entry<String, String> p : players.entrySet()) {
            s = sub(s, Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(p.getKey()) + "(?![A-Za-z0-9_])"), m -> p.getValue());
        }
        return s;
    }

    private String ip(String ip) {
        if (ip.startsWith("127.") || ip.equals("0.0.0.0")) {
            return ip; // loopback and "any": a clue, not a secret
        }
        String[] p = ip.split("\\.");
        int a = Integer.parseInt(p[0]);
        int b = Integer.parseInt(p[1]);
        boolean lan = a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168) || (a == 169 && b == 254)
                || (a == 100 && b >= 64 && b <= 127);
        return lan ? "<lan-ip>" : "<ip>";
    }

    private String replaceFolder(String s, String folder, String label) {
        String slashed = folder.replace('\\', '/');
        String back = folder.replace('/', '\\');
        String out = s;
        for (String v : new String[] {folder, slashed, back}) {
            if (out.toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT))) {
                out = Pattern.compile(Pattern.quote(v), Pattern.CASE_INSENSITIVE).matcher(out).replaceAll(r -> {
                    replacements++;
                    return Matcher.quoteReplacement(label);
                });
            }
        }
        return out;
    }

    private String sub(String s, Pattern p, java.util.function.Function<Matcher, String> f) {
        Matcher m = p.matcher(s);
        StringBuilder b = null;
        int last = 0;
        while (m.find()) {
            String rep = f.apply(m);
            if (rep.equals(m.group())) {
                continue;
            }
            replacements++;
            if (b == null) {
                b = new StringBuilder();
            }
            b.append(s, last, m.start()).append(rep);
            last = m.end();
        }
        if (b == null) {
            return s;
        }
        return b.append(s, last, s.length()).toString();
    }

    /** Consecutive lines that are equal apart from their time stamp become one line plus "(repeated N more times)". */
    static String collapse(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String key = STAMP.matcher(line).replaceFirst("");
            int j = i + 1;
            while (j < lines.size() && !key.isEmpty() && STAMP.matcher(lines.get(j)).replaceFirst("").equals(key)) {
                j++;
            }
            out.add(line);
            if (j - i > 1) {
                out.add("  ... (repeated " + (j - i - 1) + " more times)");
            }
            i = j - 1;
        }
        return String.join("\n", out);
    }
}
