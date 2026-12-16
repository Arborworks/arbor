package dev.danielstephenson.arbor.api;

/**
 * A mod this mod depends on: its id and, optionally, the lowest version that works ({@code null} = any).
 *
 * @since 0.2.0
 */
public record ModDependency(String id, String minVersion) {
    @Override public String toString() {
        return minVersion == null ? id : id + ">=" + minVersion;
    }
}
