package net.minecraft.client.gui;

import net.minecraft.network.chat.Component;

/** Test stand-in (not game code): {@code getChat()}, {@code setOverlayMessage(Component, boolean)}; records what is shown. */
public class Hud {
    public final StringBuilder shown = new StringBuilder();

    public Chat getChat() { return new Chat(); }

    public void setOverlayMessage(Component text, boolean animate) {
        shown.append("overlay:").append(text).append(';');
    }

    /** {@code ChatComponent} stand-in. */
    public class Chat {
        public void addClientSystemMessage(Component text) {
            shown.append("chat:").append(text).append(';');
        }
    }
}
