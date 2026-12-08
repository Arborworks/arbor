package dev.danielstephenson.mclathe.agent;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The game version, read from {@code version.json} at the root of the game jar (present in the
 * 26.3 server bundler jar, the inner server jar and the client jar; its {@code id} is "26.3").
 * Read with a regular expression: the agent has no JSON library and needs only one string field.
 */
final class GameVersion {
    static final String RESOURCE = "version.json";
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"\\\\]{1,64})\"");

    private GameVersion() {}

    /** The {@code id} of version.json as {@code loader} sees it (null = the system loader); empty if absent. */
    static Optional<String> read(ClassLoader loader) {
        URL url = loader == null ? ClassLoader.getSystemResource(RESOURCE) : loader.getResource(RESOURCE);
        if (url == null) {
            return Optional.empty();
        }
        try (InputStream in = url.openStream()) {
            return parse(new String(in.readNBytes(64 * 1024), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            ModLoader.log("could not read " + url + ": " + e);
            return Optional.empty();
        }
    }

    /** The {@code "id"} string of a version.json document. */
    static Optional<String> parse(String json) {
        Matcher m = ID.matcher(json);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
