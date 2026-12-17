package dev.danielstephenson.arbor.api;

/**
 * How a player's chat message is shown to everybody who receives it. Fires once per message, on the server
 * thread, right where the game applies its own chat decorator, before the message is broadcast. Listeners run
 * in registration order and each sees what the one before left in {@link #content()}.
 *
 * <p><b>What stays signed.</b> The player's original text and its signature are never touched, so signed chat keeps
 * working: no client is kicked and chat validation still passes. The new text travels as the message's
 * "unsigned content" (the game's own mechanism for server-decorated chat). A vanilla client shows a decorated
 * message as <i>modified by the server</i> (the grey/yellow trust marker beside the line, with the original text
 * on hover) when the displayed text differs from what the player typed; a message left unchanged has no marker.
 * With {@code enforce-secure-profile} on or off, the behaviour is the same.
 *
 * <p>Only the message part changes: the sender's name, the {@code <name>} frame and the chat type stay the game's
 * ({@code <Steve> [Red] hello}). Commands are not chat and do not fire this event. {@link #onBeforeChat} can still cancel the
 * message; a cancelled message is not formatted.
 *
 * @since 0.8.0
 */
public interface ChatFormatEvent {
    /** The sender. */
    Player player();

    /** What the player typed, exactly (the signed text). */
    String original();

    /** The text that will be shown: the typed text until a listener changes it. */
    Text content();

    /**
     * Replaces the displayed text, for example {@code Text.literal("[Red] ").color("red").append(event.content())}.
     * Keep the original wording in it: clients mark the line as modified, and a moderator reading chat expects to
     * recognise the message. A null argument is ignored. Changing the content replaces the game's decorated
     * styling of the message with plain text.
     */
    void setContent(Text content);
}
