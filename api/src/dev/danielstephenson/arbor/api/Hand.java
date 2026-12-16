package dev.danielstephenson.arbor.api;

/**
 * The hand of an interaction ({@code InteractionHand}). The events give it as {@code handType()}; the older text form
 * {@code hand()} is deprecated.
 *
 * @since 0.8.0
 */
public enum Hand {
    MAIN_HAND, OFF_HAND;

    /** The hand for a name like {@code "MAIN_HAND"}; MAIN_HAND for any other text, including null (never throws). */
    public static Hand parse(String name) {
        return "OFF_HAND".equals(name) ? OFF_HAND : MAIN_HAND;
    }
}
