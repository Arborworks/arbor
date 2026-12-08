package dev.danielstephenson.mclathe.api;

/** Runs a command. Exceptions are caught, logged and reported to the sender as a failure. */
@FunctionalInterface
public interface CommandHandler {
    void run(CommandSender sender);
}
