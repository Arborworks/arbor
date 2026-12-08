package dev.danielstephenson.arbor.api;

/** A mod this mod depends on: its id and, optionally, the lowest version that works ({@code null} = any). */
public record ModDependency(String id, String minVersion) {
    @Override public String toString() {
        return minVersion == null ? id : id + ">=" + minVersion;
    }
}
