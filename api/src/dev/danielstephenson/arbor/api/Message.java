package dev.danielstephenson.arbor.api;

import java.nio.charset.StandardCharsets;

/**
 * One message on an Arbor network channel.
 *
 * @param channel the channel it came on, e.g. {@code "hello/ping"}
 * @param data the bytes the sender sent (a copy; yours to keep)
 * @since 0.1.0
 */
public record Message(String channel, byte[] data) {
    /** The data as UTF-8 text (for messages sent with the {@code String} overloads). */
    public String text() {
        return new String(data, StandardCharsets.UTF_8);
    }
}
