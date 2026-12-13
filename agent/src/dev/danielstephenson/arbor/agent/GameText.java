package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Text;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.Locale;
import java.util.Map;

/**
 * Turns an API {@link Text} into the game's {@code Component}, by reflection through the game's own class loader.
 * Names (javap on server-26.3): {@code Component.literal(String)}, {@code MutableComponent.append(Component)/setStyle(Style)},
 * {@code Style.EMPTY}, {@code Style.withColor(int)/withBold(Boolean)/withItalic/withUnderlined/withClickEvent(ClickEvent)/
 * withHoverEvent(HoverEvent)}, {@code ClickEvent$RunCommand(String)}, {@code ClickEvent$SuggestCommand(String)},
 * {@code ClickEvent$OpenUrl(URI)}, {@code HoverEvent$ShowText(Component)}. Text with a bad URL or colour loses just that
 * part (the rest is still sent).
 */
final class GameText {
    private static final String CHAT = "net.minecraft.network.chat.";
    /** The game's 16 chat colours (RGB, as in {@code ChatFormatting}). */
    private static final Map<String, Integer> COLORS = Map.ofEntries(
            Map.entry("black", 0x000000), Map.entry("dark_blue", 0x0000AA), Map.entry("dark_green", 0x00AA00),
            Map.entry("dark_aqua", 0x00AAAA), Map.entry("dark_red", 0xAA0000), Map.entry("dark_purple", 0xAA00AA),
            Map.entry("gold", 0xFFAA00), Map.entry("gray", 0xAAAAAA), Map.entry("dark_gray", 0x555555),
            Map.entry("blue", 0x5555FF), Map.entry("green", 0x55FF55), Map.entry("aqua", 0x55FFFF),
            Map.entry("red", 0xFF5555), Map.entry("light_purple", 0xFF55FF), Map.entry("yellow", 0xFFFF55),
            Map.entry("white", 0xFFFFFF));

    private GameText() {}

    /** The RGB value of a colour name or {@code #rrggbb}, or -1 when it is neither. */
    static int rgb(String color) {
        if (color == null) {
            return -1;
        }
        String c = color.toLowerCase(Locale.ROOT);
        Integer named = COLORS.get(c);
        if (named != null) {
            return named;
        }
        if (c.matches("#[0-9a-f]{6}")) {
            return Integer.parseInt(c.substring(1), 16);
        }
        return -1;
    }

    /** Whether a click value is acceptable: only http and https links open. */
    static URI url(String value) {
        try {
            URI u = URI.create(value);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            return scheme.equals("http") || scheme.equals("https") ? u : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The game {@code Component} for {@code text}; {@code anyGameObject} gives the class loader. */
    static Object component(Object anyGameObject, Text text) {
        return GameAccess.unchecked("Text -> Component", () -> build(anyGameObject, text, 0));
    }

    private static Object build(Object g, Text t, int depth) throws ReflectiveOperationException {
        Class<?> componentClass = Reflect.gameClass(g, CHAT + "Component");
        Object c = Reflect.call(componentClass, "literal", t.text());
        Class<?> styleClass = Reflect.gameClass(g, CHAT + "Style");
        Object style = styleClass.getField("EMPTY").get(null);
        int rgb = rgb(t.color());
        if (rgb >= 0) {
            style = Reflect.call(style, "withColor", Integer.valueOf(rgb));
        }
        if (t.isBold() != null) {
            style = Reflect.call(style, "withBold", t.isBold());
        }
        if (t.isItalic() != null) {
            style = Reflect.call(style, "withItalic", t.isItalic());
        }
        if (t.isUnderline() != null) {
            style = Reflect.call(style, "withUnderlined", t.isUnderline());
        }
        if (t.click() != null) {
            Object event = clickEvent(g, t);
            if (event != null) {
                style = Reflect.call(style, "withClickEvent", event);
            }
        }
        if (t.hover() != null && depth < 4) {
            Object shown = build(g, t.hover(), depth + 1);
            style = Reflect.call(style, "withHoverEvent", Reflect.create(Reflect.gameClass(g, CHAT + "HoverEvent$ShowText"), shown));
        }
        c = Reflect.call(c, "setStyle", style);
        for (Text e : t.extra()) {
            c = Reflect.call(c, "append", build(g, e, depth + 1));
        }
        return c;
    }

    private static Object clickEvent(Object g, Text t) throws ReflectiveOperationException {
        String value = t.clickValue();
        switch (t.click()) {
            case RUN_COMMAND:
                return Reflect.create(Reflect.gameClass(g, CHAT + "ClickEvent$RunCommand"), strip(value));
            case SUGGEST_COMMAND:
                return Reflect.create(Reflect.gameClass(g, CHAT + "ClickEvent$SuggestCommand"), value);
            case OPEN_URL:
                URI u = url(value);
                return u == null ? null : Reflect.create(Reflect.gameClass(g, CHAT + "ClickEvent$OpenUrl"), u);
            default:
                return null;
        }
    }

    /** A click's run-command value has no leading slash in the game (the game adds it), so "/x" and "x" both work. */
    static String strip(String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }
}
