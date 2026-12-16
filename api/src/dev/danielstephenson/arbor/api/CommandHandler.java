package dev.danielstephenson.arbor.api;

/**
 * Runs a command. Exceptions are caught, logged and reported to the sender as a failure.
 *
 * @since 0.1.0
 */
@FunctionalInterface
public interface CommandHandler {
    void run(CommandSender sender);
}
