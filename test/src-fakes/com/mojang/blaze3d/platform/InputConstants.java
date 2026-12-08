package com.mojang.blaze3d.platform;

/** Test stand-in (not game code): key lookup by name, {@code UNKNOWN}, {@code Key.getType/getValue}. */
public class InputConstants {
    public static final Key UNKNOWN = new Key(Type.KEYBOARD, -1);

    public static Key getKey(String name) {
        return switch (name) {
            case "key.keyboard.j" -> new Key(Type.KEYBOARD, 106);
            case "key.keyboard.k" -> new Key(Type.KEYBOARD, 107);
            case "key.keyboard.g" -> new Key(Type.KEYBOARD, 103);
            case "key.keyboard.right.bracket" -> new Key(Type.KEYBOARD, 93);
            default -> UNKNOWN;
        };
    }

    public enum Type { KEYBOARD, MOUSE }

    public static final class Key {
        private final Type type;
        private final int value;

        Key(Type type, int value) {
            this.type = type;
            this.value = value;
        }

        public Type getType() { return type; }

        public int getValue() { return value; }
    }
}
