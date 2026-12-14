package dev.danielstephenson.arbor.api;

/** The hand of an interaction ({@code InteractionHand}). Events still give the name as text; {@code handSide()} parses it. */
public enum Hand {
    MAIN_HAND, OFF_HAND;

    /** The hand for a name like {@code "MAIN_HAND"}; MAIN_HAND for any other text. */
    public static Hand parse(String name) {
        return "OFF_HAND".equals(name) ? OFF_HAND : MAIN_HAND;
    }
}
