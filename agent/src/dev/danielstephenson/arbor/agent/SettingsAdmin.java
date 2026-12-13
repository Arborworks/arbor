package dev.danielstephenson.arbor.agent;

import java.util.List;

/** What {@code /arbor settings} does on a server: list the shared config values, re-read the files, push to players. */
interface SettingsAdmin {
    /** One line per shared value: {@code mod.key = value}, with {@code (needs restart)} where it applies. */
    List<String> lines();

    /** Re-reads every mod's config file; returns how many shared values changed. */
    int reload();

    /** Sends the shared values to every joined Arbor client now. */
    void resend();
}
