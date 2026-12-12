package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads files out of a mod's own jar for {@code ModContext.resource}. */
final class ModResources {
    /** Largest file {@code resource} returns. */
    static final int MAX_BYTES = 4 * 1024 * 1024;

    private ModResources() {}

    /** The bytes of {@code path} inside {@code jar}, or null when absent, unsafe, a directory, too large or unreadable. */
    static byte[] read(Path jar, String path) {
        if (jar == null || !safe(path)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null || entry.isDirectory() || entry.getSize() > MAX_BYTES) {
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] bytes = in.readNBytes(MAX_BYTES + 1);
                return bytes.length > MAX_BYTES ? null : bytes;
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static boolean safe(String path) {
        if (path == null || path.isEmpty() || path.length() > 200 || path.startsWith("/") || path.contains("\\")
                || path.indexOf('\0') >= 0 || path.endsWith("/")) {
            return false;
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals("..") || part.equals(".")) {
                return false;
            }
        }
        return true;
    }
}
