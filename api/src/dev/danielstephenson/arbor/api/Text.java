package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Rich chat text: colours, bold/italic/underline, click and hover events, and pieces appended after each other.
 * Immutable: every method returns a new {@code Text}, so a base style can be reused.
 * <pre>
 *   Text t = Text.literal("[Accept] ").color("green").bold().runCommand("/nations accept")
 *       .hover(Text.literal("Join the nation"))
 *       .append(Text.literal("or ignore it").color("gray"));
 *   player.sendMessage(t);
 * </pre>
 * Holds no game types; Arbor converts it to the game's own text component when it is sent. Appended pieces
 * inherit the style of the text they are appended to (as in the game) unless they set their own.
 *
 * @since 0.7.0
 */
public final class Text {
    /** What a click does. */
    public enum Click { RUN_COMMAND, SUGGEST_COMMAND, OPEN_URL }

    private final String text;
    private final String color;
    private final Boolean bold;
    private final Boolean italic;
    private final Boolean underline;
    private final Click click;
    private final String clickValue;
    private final Text hover;
    private final List<Text> extra;

    private Text(String text, String color, Boolean bold, Boolean italic, Boolean underline,
                 Click click, String clickValue, Text hover, List<Text> extra) {
        this.text = text;
        this.color = color;
        this.bold = bold;
        this.italic = italic;
        this.underline = underline;
        this.click = click;
        this.clickValue = clickValue;
        this.hover = hover;
        this.extra = extra;
    }

    /** Plain text with no style (null counts as empty). */
    public static Text literal(String text) {
        return new Text(text == null ? "" : text, null, null, null, null, null, null, null, List.of());
    }

    /**
     * A colour: one of the 16 game names ({@code black, dark_blue, dark_green, dark_aqua, dark_red, dark_purple,
     * gold, gray, dark_gray, blue, green, aqua, red, light_purple, yellow, white}) or {@code #rrggbb}. Anything
     * else is ignored when the text is sent (it keeps the inherited colour).
     */
    public Text color(String color) {
        return new Text(text, color == null ? null : color.toLowerCase(Locale.ROOT), bold, italic, underline,
                click, clickValue, hover, extra);
    }

    public Text bold() { return bold(true); }

    /** A copy with bold set to {@code on}. */
    public Text bold(boolean on) {
        return new Text(text, color, on, italic, underline, click, clickValue, hover, extra);
    }

    public Text italic() { return italic(true); }

    /** A copy with italic set to {@code on}. */
    public Text italic(boolean on) {
        return new Text(text, color, bold, on, underline, click, clickValue, hover, extra);
    }

    public Text underline() { return underline(true); }

    /** A copy with underline set to {@code on}. */
    public Text underline(boolean on) {
        return new Text(text, color, bold, italic, on, click, clickValue, hover, extra);
    }

    /** Clicking runs the command as the player (a leading slash is optional). */
    public Text runCommand(String command) { return click(Click.RUN_COMMAND, command); }

    /** Clicking puts the command in the player's chat box without sending it. */
    public Text suggestCommand(String command) { return click(Click.SUGGEST_COMMAND, command); }

    /** Clicking asks the player to open the link (an http or https URL). */
    public Text openUrl(String url) { return click(Click.OPEN_URL, url); }

    private Text click(Click kind, String value) {
        return new Text(text, color, bold, italic, underline, kind, Objects.requireNonNull(value, "value"), hover, extra);
    }

    /** Shows this text when the mouse is over the piece. */
    public Text hover(Text hover) {
        return new Text(text, color, bold, italic, underline, click, clickValue, hover, extra);
    }

    /** Shows plain text when the mouse is over the piece. */
    public Text hover(String hover) {
        return hover(hover == null ? null : literal(hover));
    }

    /** This text followed by {@code next}. */
    public Text append(Text next) {
        List<Text> all = new ArrayList<>(extra);
        all.add(Objects.requireNonNull(next, "next"));
        return new Text(text, color, bold, italic, underline, click, clickValue, hover, List.copyOf(all));
    }

    /** This text followed by plain text. */
    public Text append(String next) {
        return append(literal(next));
    }

    // ---- read side (what the game conversion and tests use) ----

    /** This piece's own text, without appended pieces. */
    public String text() { return text; }

    /** The colour name or {@code #rrggbb}, or null for the inherited one. */
    public String color() { return color; }

    /** Null means inherited. */
    public Boolean isBold() { return bold; }

    public Boolean isItalic() { return italic; }

    public Boolean isUnderline() { return underline; }

    /** Null when there is no click event. */
    public Click click() { return click; }

    public String clickValue() { return clickValue; }

    /** Null when there is no hover text. */
    public Text hover() { return hover; }

    /** The appended pieces, in order. */
    public List<Text> extra() { return extra; }

    /** The text without any style, appended pieces included. */
    public String plain() {
        StringBuilder out = new StringBuilder(text);
        for (Text e : extra) {
            out.append(e.plain());
        }
        return out.toString();
    }

    @Override public String toString() { return "Text[" + plain() + "]"; }
}
