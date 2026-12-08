package net.minecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.Identifier;

/** Test stand-in (not game code): the public surface the agent uses; {@code press()} plays a key press. */
public class KeyMapping {
    private final String name;
    private final int code;
    private final Category category;
    private int clicks;

    public KeyMapping(String name, InputConstants.Type type, int code, Category category) {
        this.name = name;
        this.code = code;
        this.category = category;
    }

    public boolean consumeClick() {
        if (clicks > 0) {
            clicks--;
            return true;
        }
        return false;
    }

    public boolean isDown() { return clicks > 0; }

    public void press() { clicks++; }

    public String getName() { return name; }

    public int keyValue() { return code; }

    public Category category() { return category; }

    public static final class Category {
        private final Identifier id;

        private Category(Identifier id) { this.id = id; }

        public static Category register(Identifier id) { return new Category(id); }

        public Identifier id() { return id; }
    }
}
