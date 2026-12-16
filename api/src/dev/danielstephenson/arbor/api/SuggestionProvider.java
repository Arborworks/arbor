package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Supplies tab-completion words for a command argument, see {@link CommandBuilder#suggests}. It runs on the
 * server thread when a player presses tab, so keep it fast (read memory, not disk or network).
 *
 * @since 0.8.0
 */
@FunctionalInterface
public interface SuggestionProvider {
    /**
     * @param sender  who is typing (a player, or the console)
     * @param partial what has been typed so far for this argument (may be empty)
     * @return candidate words; Arbor keeps those that start with {@code partial} (ignoring case), drops blanks,
     *         duplicates and anything with a space, and sends at most 100. A {@code null} or an exception
     *         (logged once per command) means no suggestions.
     */
    List<String> suggest(CommandSender sender, String partial);
}
