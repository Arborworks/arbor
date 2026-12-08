package dev.danielstephenson.arbor.api;

/** Writes {@code [arbor/<mod id>] message} lines to the game's console/log. */
public interface ModLogger {
    void info(String message);

    void warn(String message);
}
