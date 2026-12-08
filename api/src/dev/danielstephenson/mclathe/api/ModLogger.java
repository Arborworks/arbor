package dev.danielstephenson.mclathe.api;

/** Writes {@code [mc-lathe/<mod id>] message} lines to the game's console/log. */
public interface ModLogger {
    void info(String message);

    void warn(String message);
}
