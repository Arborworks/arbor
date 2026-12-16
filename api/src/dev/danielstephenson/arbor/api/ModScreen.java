package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * A simple screen a mod can open with {@link Client#openScreen}: a title, lines of text and buttons,
 * laid out in one centered column. The screen closes with Escape or when a button calls
 * {@link Client#closeScreen()}. Immutable; build it with {@link #builder(String)}.
 *
 * <p>When the lines, fields and buttons are taller than the window, the column scrolls (mouse wheel or
 * the scroll bar); buttons added with {@link Builder#footerButton} stay below it. Text fields
 * ({@link Builder#field}) are edit boxes; a {@link Builder#formButton form button} gets their current
 * values, by id.
 *
 * @since 0.1.0
 */
public final class ModScreen {
    /**
     * One button: its label and what runs on the client thread when it is clicked, with the current
     * values of the screen's fields by id (empty when the screen has none). {@code footer} buttons stay
     * in view below a scrolling column.
     */
    public record Button(String label, BiConsumer<Client, Map<String, String>> action, boolean footer) {
        /** The click action for a screen without fields. */
        public Consumer<Client> onClick() {
            return c -> action.accept(c, Map.of());
        }
    }

    /** One text field: {@code id} keys its value for the buttons, {@code label} is shown above the edit box. */
    public record Field(String id, String label, String initial) {}

    /** One row of the column in the order it was added: a line of text, a field or a (non-footer) button. */
    public sealed interface Row permits Text, FieldRow, ButtonRow {}

    /** A line of text. */
    public record Text(String text) implements Row {}

    /** A field in the column. */
    public record FieldRow(Field field) implements Row {}

    /** A button in the column. */
    public record ButtonRow(Button button) implements Row {}

    private final String title;
    private final List<String> lines;
    private final List<Button> buttons;
    private final List<Row> rows;
    private final List<Button> footer;

    private ModScreen(Builder b) {
        this.title = b.title;
        this.lines = List.copyOf(b.lines);
        this.buttons = List.copyOf(b.buttons);
        this.rows = List.copyOf(b.rows);
        this.footer = b.buttons.stream().filter(Button::footer).toList();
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

    /** Every button, in the order added (footer ones too). */
    public List<Button> buttons() {
        return buttons;
    }

    /** The scrolling column: text, fields and non-footer buttons, in the order added. */
    public List<Row> rows() {
        return rows;
    }

    /** The fields, in the order added. */
    public List<Field> fields() {
        return rows.stream().filter(FieldRow.class::isInstance).map(r -> ((FieldRow) r).field()).toList();
    }

    /** The buttons that stay in view under the scrolling column. */
    public List<Button> footerButtons() {
        return footer;
    }

    /** Collects a screen's content. */
    public static final class Builder {
        private final String title;
        private final List<String> lines = new ArrayList<>();
        private final List<Button> buttons = new ArrayList<>();
        private final List<Row> rows = new ArrayList<>();

        private Builder(String title) {
            this.title = title;
        }

        /** Adds a line of text under the title. */
        public Builder line(String text) {
            String t = text == null ? "" : text;
            lines.add(t);
            rows.add(new Text(t));
            return this;
        }

        /** Adds a text field (an edit box) with a label above it; ids must be unique on the screen. */
        public Builder field(String id, String label, String initial) {
            if (id == null || id.isEmpty() || fields().stream().anyMatch(f -> f.id().equals(id))) {
                throw new IllegalArgumentException("field needs a unique id: " + id);
            }
            rows.add(new FieldRow(new Field(id, label == null ? id : label, initial == null ? "" : initial)));
            return this;
        }

        private List<Field> fields() {
            return rows.stream().filter(FieldRow.class::isInstance).map(r -> ((FieldRow) r).field()).toList();
        }

        /** Adds a button below the text; {@code onClick} runs when it is clicked. */
        public Builder button(String label, Consumer<Client> onClick) {
            if (label == null || onClick == null) {
                throw new IllegalArgumentException("button needs a label and a callback");
            }
            return add(label, (c, values) -> onClick.accept(c), false);
        }

        /** Like {@link #button}, but {@code onClick} also gets the current value of every field, by id. */
        public Builder formButton(String label, BiConsumer<Client, Map<String, String>> onClick) {
            return add(label, onClick, false);
        }

        /** A button that stays in view under the scrolling column (a Done or Save button). */
        public Builder footerButton(String label, Consumer<Client> onClick) {
            if (onClick == null) {
                throw new IllegalArgumentException("button needs a label and a callback");
            }
            return add(label, (c, values) -> onClick.accept(c), true);
        }

        /** A footer button that also gets the field values. */
        public Builder footerFormButton(String label, BiConsumer<Client, Map<String, String>> onClick) {
            return add(label, onClick, true);
        }

        private Builder add(String label, BiConsumer<Client, Map<String, String>> action, boolean footer) {
            if (label == null || action == null) {
                throw new IllegalArgumentException("button needs a label and a callback");
            }
            Button b = new Button(label, action, footer);
            buttons.add(b);
            if (!footer) {
                rows.add(new ButtonRow(b));
            }
            return this;
        }

        public ModScreen build() {
            return new ModScreen(this);
        }
    }
}
