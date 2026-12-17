package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * "Save a report": one zip a player or server owner can attach to a bug report. It holds the game log (last 2 MB),
 * the newest 3 crash reports, the mod list with versions and jar hashes, a short mod-set code, the mods' config
 * files, and a {@code manifest.txt} that says what is inside and what was left out. Every text passes
 * {@link Redactor} (user names, player names, IP addresses, tokens, e-mail addresses, UUIDs, home paths).
 *
 * <p>Files are named one by one from an allow-list ({@link #allowed}); nothing is searched for, and nothing under a
 * world, saves or backup folder, or {@code arbor-data} (mod data), is ever read.
 */
final class SupportReport {
    static final long LOG_BYTES = 2L * 1024 * 1024;
    static final long CRASH_BYTES = 256L * 1024;
    static final long CONFIG_BYTES = 64L * 1024;
    static final int CRASH_REPORTS = 3;
    /** Folders (and any path segment) a report never reads from. */
    private static final Set<String> DENIED = Set.of("saves", "world", "backups", "arbor-data", "arbor-packs", "screenshots");
    /** The only top-level folders a text file may come from. */
    private static final Set<String> ALLOWED_ROOTS = Set.of("logs", "crash-reports", "config");
    /** Config files that name players or secrets: listed as skipped. */
    private static final Set<String> SKIPPED_CONFIG = Set.of("arbor-permissions.properties");

    /** One mod for the list: id, version, display name. */
    record Mod(String id, String version, String name) {}

    /** What the report describes; the game folder is the folder that holds {@code mods/}. */
    record Inputs(Path gameDir, Path modsDir, String side, String arborVersion, String gameVersion, List<Mod> mods,
                  List<String> notLoaded, Instant when) {}

    /** Builds the report for the running game from the mod registry; returns the zip's path. */
    static Path create(ModRegistry registry, String side) throws IOException {
        Path mods = registry.modsDir();
        if (mods == null) {
            throw new IOException("the mods folder is not known yet");
        }
        Path gameDir = mods.toAbsolutePath().normalize().getParent();
        List<Mod> list = registry.mods().stream().map(i -> new Mod(i.id(), i.version(), i.name())).toList();
        List<String> problems = registry.notLoaded().stream().map(n -> n.id() + ": " + n.reason()).toList();
        String game = ArborAgent.GAME_VERSION.get();
        return write(new Inputs(gameDir, mods, side, Versions.ARBOR, game == null ? "unknown" : game, list, problems,
                Instant.now()));
    }

    /** "arbor-reports/arbor-report-...zip": the path shown to the player, relative to the game folder. */
    static String shown(Path zip) {
        return zip.getParent().getFileName() + "/" + zip.getFileName();
    }

    private final Inputs in;
    private final Redactor redactor;
    private final List<String> included = new ArrayList<>();
    private final List<String> skipped = new ArrayList<>();

    private SupportReport(Inputs in, Redactor redactor) {
        this.in = in;
        this.redactor = redactor;
    }

    /** The redactor for a machine: the OS user, the home and game folders, the Java folder. */
    static Redactor redactorFor(Path gameDir) {
        Redactor r = new Redactor().user(System.getProperty("user.name"));
        r.path(gameDir.toAbsolutePath().normalize().toString(), "<game-dir>");
        r.path(System.getProperty("user.home"), "<home>");
        r.path(System.getProperty("java.home"), "<java>");
        // Known player names (the game's own lists) are used only as words to remove; the files are not included.
        for (String list : new String[] {"usercache.json", "ops.json", "whitelist.json", "banned-players.json"}) {
            Path f = gameDir.resolve(list);
            try {
                if (Files.isRegularFile(f) && Files.size(f) < 4L * 1024 * 1024) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"([^\"]{3,32})\"")
                            .matcher(Files.readString(f, StandardCharsets.UTF_8));
                    while (m.find()) {
                        r.player(m.group(1));
                    }
                }
            } catch (IOException | RuntimeException e) {
                // an unreadable list only means fewer known names
            }
        }
        return r;
    }

    /** True when {@code file} is one a report may read: inside the game folder, a regular file, under an allowed root. */
    static boolean allowed(Path gameDir, Path file) {
        try {
            Path root = gameDir.toRealPath();
            Path real = file.toRealPath();
            if (!real.startsWith(root) || !Files.isRegularFile(real)) {
                return false;
            }
            Path rel = root.relativize(real);
            if (rel.getNameCount() < 2 || !ALLOWED_ROOTS.contains(rel.getName(0).toString())) {
                return false;
            }
            for (Path part : rel) {
                if (DENIED.contains(part.toString().toLowerCase(java.util.Locale.ROOT))) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Writes {@code <game>/arbor-reports/arbor-report-<time>.zip} and returns its path. */
    static Path write(Inputs in) throws IOException {
        Path gameDir = in.gameDir().toAbsolutePath().normalize();
        Path folder = Files.createDirectories(gameDir.resolve("arbor-reports"));
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(in.when());
        Path zip = folder.resolve("arbor-report-" + stamp + ".zip");
        SupportReport r = new SupportReport(in, redactorFor(gameDir));
        Path tmp = folder.resolve(zip.getFileName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp); ZipOutputStream z = new ZipOutputStream(out)) {
            r.fill(z, gameDir);
        }
        Files.move(tmp, zip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return zip;
    }

    private void fill(ZipOutputStream z, Path gameDir) throws IOException {
        entry(z, "mods.txt", modsText());
        entry(z, "environment.txt", environmentText());
        copyTail(z, gameDir, gameDir.resolve("logs").resolve("latest.log"), "logs/latest.log", LOG_BYTES);
        List<Path> crashes = newest(gameDir.resolve("crash-reports"), CRASH_REPORTS);
        for (Path c : crashes) {
            copyTail(z, gameDir, c, "crash-reports/" + c.getFileName(), CRASH_BYTES);
        }
        if (crashes.isEmpty()) {
            skipped.add("crash-reports: none found");
        }
        Path config = gameDir.resolve("config");
        if (Files.isDirectory(config)) {
            try (Stream<Path> files = Files.list(config)) {
                for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".properties")).sorted().toList()) {
                    String name = f.getFileName().toString();
                    if (SKIPPED_CONFIG.contains(name)) {
                        skipped.add("config/" + name + ": names players");
                    } else {
                        copyTail(z, gameDir, f, "config/" + name, CONFIG_BYTES);
                    }
                }
            }
        }
        skipped.add("worlds, saves, backups and arbor-data (mod data): never read");
        skipped.add("JVM arguments and environment variables: not collected");
        entry(z, "manifest.txt", manifestText());
    }

    private String manifestText() {
        StringBuilder b = new StringBuilder("Arbor support report\n");
        b.append("Made: ").append(in.when()).append('\n');
        b.append("Arbor ").append(in.arborVersion()).append(", Minecraft ").append(in.gameVersion())
                .append(", side ").append(in.side()).append("\n\n");
        b.append("Included (every text passed the redactor; ").append(redactor.replacements())
                .append(" thing(s) replaced so far):\n");
        for (String s : included) {
            b.append("  ").append(s).append('\n');
        }
        b.append("\nLeft out:\n");
        for (String s : skipped) {
            b.append("  ").append(s).append('\n');
        }
        b.append("\nRemoved or replaced: your user name and home folder, player names (<player-N>), IP addresses ")
                .append("(<ip>, <lan-ip>, <ipv6>; loopback stays), tokens, passwords and webhook URLs, e-mail addresses, UUIDs.\n");
        b.append("Not removed: server addresses written as names (play.example.net), and the names of other players that only\n")
                .append("appear in chat text. ");
        b.append("Read the files before you send them; the redactor is thorough but not magic.\n");
        return redactor.redactText(b.toString());
    }

    private String modsText() throws IOException {
        StringBuilder b = new StringBuilder("Loaded mods (" + in.mods().size() + ")\n");
        for (Mod m : in.mods()) {
            b.append("  ").append(m.id()).append(m.version().isEmpty() ? "" : "  v" + m.version())
                    .append(m.name().equals(m.id()) ? "" : "  " + m.name()).append('\n');
        }
        if (!in.notLoaded().isEmpty()) {
            b.append("\nNot loaded\n");
            in.notLoaded().forEach(s -> b.append("  ").append(s).append('\n'));
        }
        Map<String, String> jars = jars(in.modsDir());
        b.append("\nMod jars (file, sha256)\n");
        jars.forEach((n, h) -> b.append("  ").append(n).append(".jar  ").append(h).append('\n'));
        b.append("\nMod-set code: ").append(setCode(jars)).append('\n');
        included.add("mods.txt (loaded mods, not-loaded reasons, jar hashes, mod-set code)");
        return redactor.redactText(b.toString());
    }

    /** Every jar in the mods folder: name without ".jar" to sha256, sorted. */
    static Map<String, String> jars(Path modsDir) throws IOException {
        Map<String, String> set = new TreeMap<>();
        if (modsDir == null || !Files.isDirectory(modsDir)) {
            return set;
        }
        try (Stream<Path> files = Files.list(modsDir)) {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".jar")).toList()) {
                String n = p.getFileName().toString();
                try (java.io.InputStream s = Files.newInputStream(p)) {
                    MessageDigest d = MessageDigest.getInstance("SHA-256");
                    byte[] buf = new byte[65536];
                    for (int k; (k = s.read(buf)) > 0; ) {
                        d.update(buf, 0, k);
                    }
                    StringBuilder hex = new StringBuilder();
                    for (byte x : d.digest()) {
                        hex.append(String.format("%02x", x));
                    }
                    set.put(n.substring(0, n.length() - 4), hex.toString());
                } catch (java.security.NoSuchAlgorithmException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return set;
    }

    /** First 12 hex characters of sha256 over the sorted "name sha256" lines: equal sets give equal codes. */
    static String setCode(Map<String, String> jars) {
        StringBuilder b = new StringBuilder();
        new TreeMap<>(jars).forEach((n, h) -> b.append(n).append(' ').append(h).append('\n'));
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte x : d) {
                hex.append(String.format("%02x", x));
            }
            return hex.substring(0, 12);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String environmentText() {
        included.add("environment.txt (Arbor, game, Java and operating system versions)");
        return redactor.redactText("Arbor " + in.arborVersion() + "\nMinecraft " + in.gameVersion() + "\nSide " + in.side()
                + "\nJava " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")"
                + "\nOS " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " "
                + System.getProperty("os.arch") + "\n");
    }

    private void copyTail(ZipOutputStream z, Path gameDir, Path file, String name, long maxBytes) throws IOException {
        if (!Files.exists(file)) {
            skipped.add(name + ": not found");
            return;
        }
        if (!allowed(gameDir, file)) {
            skipped.add(name + ": not on the allow-list");
            return;
        }
        long size = Files.size(file);
        String text;
        try (var ch = Files.newByteChannel(file)) {
            long from = Math.max(0, size - maxBytes);
            ch.position(from);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate((int) (size - from));
            while (buf.hasRemaining() && ch.read(buf) > 0) {
                // fill
            }
            text = new String(buf.array(), 0, buf.position(), StandardCharsets.UTF_8);
            if (from > 0) {
                int nl = text.indexOf('\n');
                text = "(the first " + from + " bytes of this file were left out)\n" + (nl >= 0 ? text.substring(nl + 1) : text);
            }
        }
        entry(z, name, redactor.redactText(text));
        included.add(name + (size > maxBytes ? " (last " + maxBytes / 1024 + " KB)" : ""));
    }

    private static List<Path> newest(Path dir, int count) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".txt"))
                    .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed()).limit(count).toList();
        }
    }

    private static void entry(ZipOutputStream z, String name, String text) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(0);
        z.putNextEntry(e);
        z.write(text.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
