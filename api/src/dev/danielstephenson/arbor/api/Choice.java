package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * An argument restricted to a fixed set of words, made with {@link ArgType#choice}. Tab completion offers
 * the words that start with what was typed (the game's client asks the server); any other word is refused
 * with the game's own red error and the handler does not run. Matching ignores case and
 * {@link CommandArgs#string} returns the word as spelled here.
 *
 * @since 0.6.0
 */
public record Choice(List<String> values) {
    public Choice {
        values = List.copyOf(values);
    }
}
