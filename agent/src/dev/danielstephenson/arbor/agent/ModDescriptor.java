package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModDependency;
import dev.danielstephenson.arbor.api.ModInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/** Reads {@code arbor-mod.properties} from a mod jar (format: docs/mod-metadata.md). */
final class ModDescriptor {
    static final String FILE = "arbor-mod.properties";

    private ModDescriptor() {}

    /** The properties text of the jar's descriptor, or null if it has none. */
    static String read(Path jar) throws IOException {
        try (JarFile f = new JarFile(jar.toFile())) {
            ZipEntry e = f.getEntry(FILE);
            if (e == null) {
                return null;
            }
            try (InputStream in = f.getInputStream(e)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }

    /** What a mod without a descriptor gets: its own id, no version, no dependencies. */
    static ModInfo plain(String id) {
        return new ModInfo(id, "unknown", id, "", List.of(), null, List.of(), List.of());
    }

    /** Parses descriptor text; throws IllegalArgumentException with a short reason when it is unusable. */
    static ModInfo parse(String text) {
        Properties p = new Properties();
        try {
            p.load(new StringReader(text));
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalArgumentException("unreadable " + FILE + ": " + e.getMessage());
        }
        String id = value(p, "id");
        if (id == null) {
            throw new IllegalArgumentException(FILE + " has no id");
        }
        String version = value(p, "version");
        if (version != null && !Versions.valid(version)) {
            throw new IllegalArgumentException("bad version " + version);
        }
        String requires = value(p, "requires-arbor");
        if (requires != null && !Versions.valid(requires)) {
            throw new IllegalArgumentException("bad requires-arbor " + requires);
        }
        String name = value(p, "name");
        String description = value(p, "description");
        return new ModInfo(id, version == null ? "unknown" : version, name == null ? id : name,
                description == null ? "" : description, list(value(p, "authors")), requires,
                deps(value(p, "depends")), deps(value(p, "optional-depends")));
    }

    /** The experimental features a descriptor opts into ({@code experimental=registries,...}); empty if none. */
    static java.util.Set<String> experimental(String text) {
        Properties p = new Properties();
        try {
            p.load(new StringReader(text));
        } catch (IOException | IllegalArgumentException e) {
            return java.util.Set.of();
        }
        return java.util.Set.copyOf(list(value(p, "experimental")));
    }

    private static String value(Properties p, String key) {
        String v = p.getProperty(key);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static List<String> list(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null) {
            for (String s : csv.split(",")) {
                if (!s.isBlank()) {
                    out.add(s.trim());
                }
            }
        }
        return List.copyOf(out);
    }

    /** "a, b>=1.2": ids with an optional minimum version. */
    private static List<ModDependency> deps(String csv) {
        List<ModDependency> out = new ArrayList<>();
        for (String s : list(csv)) {
            int at = s.indexOf(">=");
            String id = (at < 0 ? s : s.substring(0, at)).trim();
            String min = at < 0 ? null : s.substring(at + 2).trim();
            if (id.isEmpty() || (min != null && !Versions.valid(min))) {
                throw new IllegalArgumentException("bad dependency '" + s + "' (use id or id>=version)");
            }
            out.add(new ModDependency(id, min));
        }
        return List.copyOf(out);
    }
}
