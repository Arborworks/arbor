package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A simple screen a mod can open with {@link Client#openScreen}: a title, lines of text and buttons,
 * laid out in one centered column. The screen closes with Escape or when a button calls
 * {@link Client#closeScreen()}. Immutable; build it with {@link #builder(String)}.
 */
public final class ModScreen {
    /** One button: its label and what runs on the client thread when it is clicked. */
    public record Button(String label, Consumer<Client> onClick) {}

    private final String title;
    private final List<String> lines;
    private final List<Button> buttons;

    private ModScreen(Builder b) {
        this.title = b.title;
        this.lines = List.copyOf(b.lines);
        this.buttons = List.copyOf(b.buttons);
    }

    public static Builder builder(String title) {
        if (title == null) {
            throw new IllegalArgumentException("screen title is null");
        }
        return new Builder(title);
    }

    public String title() {
        return title;
    }

    public List<String> lines() {
        return lines;
    }

    public List<Button> buttons() {
        return buttons;
    }

    /** Collects a screen's content. */
    public static final class Builder {
        private final String title;
        private final List<String> lines = new ArrayList<>();
        private final List<Button> buttons = new ArrayList<>();

        private Builder(String title) {
            this.title = title;
        }

        /** Adds a line of text under the title. */
        public Builder line(String text) {
            lines.add(text == null ? "" : text);
            return this;
        }

        /** Adds a button below the text; {@code onClick} runs when it is clicked. */
        public Builder button(String label, Consumer<Client> onClick) {
            if (label == null || onClick == null) {
                throw new IllegalArgumentException("button needs a label and a callback");
            }
            buttons.add(new Button(label, onClick));
            return this;
        }

        public ModScreen build() {
            return new ModScreen(this);
        }
    }
}
