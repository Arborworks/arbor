package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A form for the game's own dialog screen, shown to an <b>unmodified</b> client by {@link Player#showDialog}: a title,
 * lines of text, inputs (text, toggle, number range, one-of-several options) and buttons. Build one with
 * {@link #builder(String)}. A spec is immutable and can be shown to many players.
 *
 * <p>What a dialog cannot do (use {@link Player#openScreen} for those, which needs the Arbor client): rows and columns,
 * images, live updates after it is shown, validation while typing. Input keys and button ids are
 * {@code [a-z0-9_.-]{1,32}}, unique inside the spec. Limits: title 128 characters, 16 body lines of 2000 characters,
 * 16 inputs, 16 options per input, 12 buttons, labels 128 characters.
 *
 * @since 0.8.0
 */
public final class DialogSpec {
    /** Keys and ids. */
    public static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,32}");
    public static final int MAX_TITLE = 128;
    public static final int MAX_BODY_LINES = 16;
    public static final int MAX_BODY_TEXT = 2000;
    public static final int MAX_INPUTS = 16;
    public static final int MAX_OPTIONS = 16;
    public static final int MAX_BUTTONS = 12;
    public static final int MAX_LABEL = 128;
    /** The longest text a text input may allow. */
    public static final int MAX_TEXT = 1024;

    /** One input. {@code key} is where its answer appears in {@link DialogAnswer#values()}. */
    public sealed interface Input permits TextInput, ToggleInput, NumberInput, OptionInput {
        String key();
        String label();
    }

    /** A line of text (or several lines when {@code maxLines} is above 1). */
    public record TextInput(String key, String label, String initial, int maxLength, int maxLines) implements Input {}

    /** A checkbox; its answer is {@code "true"} or {@code "false"}. */
    public record ToggleInput(String key, String label, boolean initial) implements Input {}

    /** A slider from {@code min} to {@code max}; {@code step} 0 means continuous. The answer is the number as text. */
    public record NumberInput(String key, String label, double min, double max, double step, double initial) implements Input {}

    /** A cycle of options; the answer is the chosen option's {@code id}. */
    public record OptionInput(String key, String label, List<Option> options, String initial) implements Input {}

    /** One choice of an {@link OptionInput}. */
    public record Option(String id, String label) {}

    /** A button; its {@code id} is {@link DialogAnswer#button()} when pressed. */
    public record Button(String id, String label) {}

    private final String title;
    private final List<String> body;
    private final List<Input> inputs;
    private final List<Button> buttons;
    private final boolean canClose;

    private DialogSpec(Builder b) {
        this.title = b.title;
        this.body = List.copyOf(b.body);
        this.inputs = List.copyOf(b.inputs);
        this.buttons = List.copyOf(b.buttons);
        this.canClose = b.canClose;
    }

    public String title() { return title; }
    public List<String> body() { return body; }
    public List<Input> inputs() { return inputs; }
    public List<Button> buttons() { return buttons; }
    /** Whether Escape closes the dialog without answering (default true). */
    public boolean canClose() { return canClose; }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    /** Collects a dialog. Every method checks its arguments and throws {@link IllegalArgumentException}. */
    public static final class Builder {
        private final String title;
        private final List<String> body = new ArrayList<>();
        private final List<Input> inputs = new ArrayList<>();
        private final List<Button> buttons = new ArrayList<>();
        private boolean canClose = true;

        private Builder(String title) {
            this.title = checked("title", title, MAX_TITLE);
        }

        /** A paragraph above the inputs. Newlines are kept. */
        public Builder body(String text) {
            if (body.size() >= MAX_BODY_LINES) {
                throw new IllegalArgumentException("at most " + MAX_BODY_LINES + " body lines");
            }
            body.add(checked("body", text, MAX_BODY_TEXT));
            return this;
        }

        /** A one-line text input. */
        public Builder text(String key, String label, String initial, int maxLength) {
            return add(new TextInput(newKey(key), checked("label", label, MAX_LABEL), initial == null ? "" : initial,
                    checkLength(maxLength, initial), 1));
        }

        /** A multi-line text input of up to {@code maxLines} lines. */
        public Builder textArea(String key, String label, String initial, int maxLength, int maxLines) {
            if (maxLines < 1 || maxLines > 32) {
                throw new IllegalArgumentException("maxLines must be 1..32");
            }
            return add(new TextInput(newKey(key), checked("label", label, MAX_LABEL), initial == null ? "" : initial,
                    checkLength(maxLength, initial), maxLines));
        }

        /** A checkbox. */
        public Builder toggle(String key, String label, boolean initial) {
            return add(new ToggleInput(newKey(key), checked("label", label, MAX_LABEL), initial));
        }

        /** A slider; {@code step} 0 for continuous. */
        public Builder number(String key, String label, double min, double max, double step, double initial) {
            if (!(Double.isFinite(min) && Double.isFinite(max) && Double.isFinite(step) && Double.isFinite(initial))
                    || min >= max || step < 0 || initial < min || initial > max) {
                throw new IllegalArgumentException("number " + key + ": need finite min < max, step >= 0, initial in range");
            }
            return add(new NumberInput(newKey(key), checked("label", label, MAX_LABEL), min, max, step, initial));
        }

        /** A cycle of options; {@code initial} is an option id, or null for the first. */
        public Builder options(String key, String label, String initial, Option... options) {
            if (options == null || options.length < 1 || options.length > MAX_OPTIONS) {
                throw new IllegalArgumentException("options " + key + ": 1.." + MAX_OPTIONS + " options");
            }
            List<Option> list = new ArrayList<>();
            for (Option o : options) {
                if (o == null || !ID.matcher(String.valueOf(o.id())).matches()) {
                    throw new IllegalArgumentException("option ids must match " + ID.pattern());
                }
                checked("option label", o.label(), MAX_LABEL);
                if (list.stream().anyMatch(x -> x.id().equals(o.id()))) {
                    throw new IllegalArgumentException("duplicate option id " + o.id());
                }
                list.add(o);
            }
            String first = initial == null ? list.get(0).id() : initial;
            if (list.stream().noneMatch(x -> x.id().equals(first))) {
                throw new IllegalArgumentException("initial option " + initial + " is not one of the options");
            }
            return add(new OptionInput(newKey(key), checked("label", label, MAX_LABEL), list, first));
        }

        /** A button. At least one is required; the first is the default. Pressing any closes the dialog. */
        public Builder button(String id, String label) {
            if (buttons.size() >= MAX_BUTTONS) {
                throw new IllegalArgumentException("at most " + MAX_BUTTONS + " buttons");
            }
            if (id == null || !ID.matcher(id).matches() || buttons.stream().anyMatch(b -> b.id().equals(id))) {
                throw new IllegalArgumentException("button id must match " + ID.pattern() + " and be unique: " + id);
            }
            buttons.add(new Button(id, checked("label", label, MAX_LABEL)));
            return this;
        }

        /** Whether Escape closes the dialog (nothing is sent to the server then). Default true. */
        public Builder canClose(boolean canClose) {
            this.canClose = canClose;
            return this;
        }

        public DialogSpec build() {
            if (buttons.isEmpty()) {
                throw new IllegalArgumentException("a dialog needs at least one button");
            }
            return new DialogSpec(this);
        }

        private Builder add(Input input) {
            if (inputs.size() >= MAX_INPUTS) {
                throw new IllegalArgumentException("at most " + MAX_INPUTS + " inputs");
            }
            inputs.add(input);
            return this;
        }

        private String newKey(String key) {
            if (key == null || !ID.matcher(key).matches() || inputs.stream().anyMatch(i -> i.key().equals(key))) {
                throw new IllegalArgumentException("input key must match " + ID.pattern() + " and be unique: " + key);
            }
            return key;
        }

        private static int checkLength(int maxLength, String initial) {
            if (maxLength < 1 || maxLength > MAX_TEXT) {
                throw new IllegalArgumentException("maxLength must be 1.." + MAX_TEXT);
            }
            if (initial != null && initial.length() > maxLength) {
                throw new IllegalArgumentException("initial text is longer than maxLength");
            }
            return maxLength;
        }

        private static String checked(String what, String value, int max) {
            if (value == null || value.length() > max) {
                throw new IllegalArgumentException(what + " must be 0.." + max + " characters and not null");
            }
            return value;
        }
    }
}
