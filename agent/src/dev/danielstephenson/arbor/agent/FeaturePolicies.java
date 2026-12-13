package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Server-to-client feature policies ({@code minimap=off}), carried on the {@code arbor/caps} channel as
 * {@code p.<key>=<value>} entries next to {@code ui=<version>}. Pure (no game types): validation, the wire
 * form, and the optional {@code config/arbor-policies.properties} file. Keys and values are lower-case
 * {@code [a-z0-9_.-]}, 1 to {@value #MAX_LENGTH} characters; at most {@value #MAX_POLICIES} of them.
 */
final class FeaturePolicies {
    static final int MAX_LENGTH = 24;
    static final int MAX_POLICIES = 16;
    /** Longest caps message either side accepts (16 entries of at most 54 bytes, plus {@code ui=}). */
    static final int MAX_CAPS_BYTES = 1024;
    static final String PREFIX = "p.";
    private static final Pattern TOKEN = Pattern.compile("[a-z0-9_.-]{1," + MAX_LENGTH + "}");

    private final Map<String, String> values = new TreeMap<>();

    static boolean validToken(String s) {
        return s != null && TOKEN.matcher(s).matches();
    }

    static void checkKey(String key) {
        if (!validToken(key)) {
            throw new IllegalArgumentException("bad policy key " + key + ": 1 to " + MAX_LENGTH + " characters of [a-z0-9_.-]");
        }
    }

    synchronized void set(String key, String value) {
        checkKey(key);
        if (!validToken(value)) {
            throw new IllegalArgumentException("bad policy value " + value + " for " + key + ": 1 to " + MAX_LENGTH
                    + " characters of [a-z0-9_.-]");
        }
        if (!values.containsKey(key) && values.size() >= MAX_POLICIES) {
            throw new IllegalArgumentException("at most " + MAX_POLICIES + " feature policies");
        }
        values.put(key, value);
    }

    synchronized void clear(String key) {
        checkKey(key);
        values.remove(key);
    }

    synchronized Map<String, String> snapshot() {
        return Collections.unmodifiableMap(new TreeMap<>(values));
    }

    /** Reads {@code key=value} lines; a bad line is skipped and reported to {@code onBad}. Values set earlier are kept. */
    void load(Path file, java.util.function.Consumer<String> onBad) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            onBad.accept("cannot read " + file + ": " + e.getMessage());
            return;
        }
        for (String key : new TreeSet<>(p.stringPropertyNames())) {
            try {
                set(key, p.getProperty(key).trim());
            } catch (IllegalArgumentException e) {
                onBad.accept(file.getFileName() + ": " + e.getMessage());
            }
        }
    }

    /** The caps message the server sends: only {@code ui=<version>}, so it stays far under an old peer's 256 characters. */
    static String encodeCaps(int uiVersion) {
        return "ui=" + uiVersion;
    }

    /** The policy message (channel {@code arbor/policy}): every policy as {@code p.<key>=<value>}, in key order. */
    static String encodePolicies(Map<String, String> policies) {
        StringBuilder s = new StringBuilder();
        policies.forEach((k, v) -> s.append(s.length() == 0 ? "" : ",").append(PREFIX).append(k).append('=').append(v));
        return s.toString();
    }

    /** {@code ui=N} first, then the policies: the old single-message form (kept for tests of old peers). */
    static String encode(int uiVersion, Map<String, String> policies) {
        String p = encodePolicies(policies);
        return p.isEmpty() ? encodeCaps(uiVersion) : encodeCaps(uiVersion) + "," + p;
    }

    /**
     * The policies of a caps message (the client's reading of the server's). Bad entries are ignored, so a newer
     * server cannot break an older client; an oversized message gives none.
     */
    static Map<String, String> parse(String caps) {
        Map<String, String> out = new TreeMap<>();
        if (caps == null || caps.length() > MAX_CAPS_BYTES) {
            return out;
        }
        for (String part : caps.split(",")) {
            if (!part.startsWith(PREFIX)) {
                continue;
            }
            int eq = part.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = part.substring(PREFIX.length(), eq);
            String value = part.substring(eq + 1);
            if (validToken(key) && validToken(value) && out.size() < MAX_POLICIES) {
                out.put(key, value);
            }
        }
        return out;
    }
}
