package net.minecraft.network.chat;

/** Test stand-in (not game code): the public name {@code Component.literal(String)} the agent reflects on. */
public final class Component {
    private final String text;

    private Component(String text) {
        this.text = text;
    }

    public static Component literal(String text) {
        return new Component(text);
    }

    @Override public String toString() {
        return text;
    }
}
