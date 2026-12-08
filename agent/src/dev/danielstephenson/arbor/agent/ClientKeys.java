package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.KeyBinding;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Mod keys as real game key mappings. 26.3 (javap): {@code Options.keyMappings} is a public final
 * {@code KeyMapping[]} built in the {@code Options} constructor and read by {@code load()} (options.txt),
 * {@code save()} and the Controls screen; so the hook goes right before the constructor's call to
 * {@code load()}, where the array is replaced (reflection on the final field) by one that also holds the
 * mod keys. A {@code KeyMapping} registers itself with the game's key tables when it is constructed
 * ({@code KeyMapping(String, InputConstants.Type, int, KeyMapping.Category)}), so key presses reach it
 * like any other: the client tick polls {@code consumeClick()} (the same call the game's own keys use).
 *
 * <p>Names shown in Controls are translation keys; arbor adds its own entries to the language the game
 * builds ({@code ClientLanguage.storage}, replaced in the constructor hook).
 */
final class ClientKeys {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern KEY_NAME = Pattern.compile("[A-Z0-9_]{1,40}");

    private record Registered(String modId, String id, String label, String keyName, int keyCode,
                              String category, Consumer<Client> onPressed) {
        String translationKey() {
            return "key.arbor." + modId + "." + id;
        }

        String categoryPath() {
            String slug = category.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
            return modId + "." + (slug.isEmpty() ? "keys" : slug);
        }
    }

    private final List<Registered> registered = new CopyOnWriteArrayList<>();
    /** The game's KeyMapping for each registered key, once the options exist. */
    private final Map<Registered, Object> mappings = new java.util.concurrent.ConcurrentHashMap<>();
    /** Translation entries to add to the game's language. */
    private final Map<String, String> translations = new HashMap<>();
    private volatile boolean installed;

    KeyBinding register(String modId, String id, String label, String keyName, int keyCode, String category,
                        Consumer<Client> onPressed) {
        if (installed) {
            throw new IllegalStateException("keys must be registered in onLoad, before the game builds its options");
        }
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("key id must match [a-z0-9_-]{1,64}: " + id);
        }
        if (label == null || category == null || onPressed == null) {
            throw new IllegalArgumentException("key needs a label, a category and a callback");
        }
        if (keyName != null && !KEY_NAME.matcher(keyName).matches()) {
            throw new IllegalArgumentException("key name must look like G, F7 or RIGHT_BRACKET: " + keyName);
        }
        for (Registered r : registered) {
            if (r.modId().equals(modId) && r.id().equals(id)) {
                throw new IllegalArgumentException("key " + id + " is already registered by " + modId);
            }
        }
        Registered r = new Registered(modId, id, label, keyName, keyCode, category, onPressed);
        registered.add(r);
        return new KeyBinding() {
            @Override public String id() { return id; }
            @Override public boolean isDown() {
                Object m = mappings.get(r);
                return m != null && Boolean.TRUE.equals(GameAccess.unchecked("KeyMapping.isDown",
                        () -> Reflect.call(m, "isDown")));
            }
        };
    }

    boolean any() {
        return !registered.isEmpty();
    }

    /** The game key name for an API name: "RIGHT_BRACKET" -> "key.keyboard.right.bracket". */
    static String gameKeyName(String apiName) {
        return "key.keyboard." + apiName.toLowerCase(Locale.ROOT).replace('_', '.');
    }

    /** Hook {@code client_options}: {@code options} is the {@code Options} being built (before its load()). */
    void install(Object options) {
        if (registered.isEmpty()) {
            installed = true;
            return;
        }
        try {
            Class<?> keyMapping = Reflect.gameClass(options, "net.minecraft.client.KeyMapping");
            Class<?> category = Reflect.gameClass(options, "net.minecraft.client.KeyMapping$Category");
            Class<?> identifier = Reflect.gameClass(options, "net.minecraft.resources.Identifier");
            Class<?> input = Reflect.gameClass(options, "com.mojang.blaze3d.platform.InputConstants");
            Class<?> inputType = Reflect.gameClass(options, "com.mojang.blaze3d.platform.InputConstants$Type");
            Map<String, Object> categories = new HashMap<>();
            List<Object> added = new ArrayList<>();
            for (Registered r : registered) {
                Object cat = categories.get(r.categoryPath());
                if (cat == null) {
                    Object id = Reflect.call(identifier, "fromNamespaceAndPath", "arbor", r.categoryPath());
                    cat = Reflect.call(category, "register", id);
                    categories.put(r.categoryPath(), cat);
                    translations.put((String) Reflect.call(id, "toLanguageKey", "key.category"), r.category());
                }
                Object type;
                int code;
                if (r.keyName() != null) {
                    Object key = r.keyName().equals("NONE") ? input.getField("UNKNOWN").get(null) : lookup(input, r);
                    type = Reflect.call(key, "getType");
                    code = (Integer) Reflect.call(key, "getValue");
                } else {
                    type = inputType.getField("KEYBOARD").get(null);
                    code = r.keyCode();
                }
                Object mapping = Reflect.create(keyMapping, r.translationKey(), type, code, cat);
                mappings.put(r, mapping);
                added.add(mapping);
                translations.put(r.translationKey(), r.label());
            }
            Field field = options.getClass().getField("keyMappings");
            field.setAccessible(true);
            Object[] old = (Object[]) field.get(options);
            Object[] all = (Object[]) Array.newInstance(keyMapping, old.length + added.size());
            System.arraycopy(old, 0, all, 0, old.length);
            for (int i = 0; i < added.size(); i++) {
                all[old.length + i] = added.get(i);
            }
            field.set(options, all);
            installed = true;
            ModLoader.log("registered " + added.size() + " mod key(s) with the game's controls");
        } catch (ReflectiveOperationException | RuntimeException e) {
            installed = true;
            ModLoader.log("could not register mod keys, the game runs without them: " + e);
        }
    }

    private static Object lookup(Class<?> input, Registered r) throws ReflectiveOperationException {
        String name = gameKeyName(r.keyName());
        Object key = Reflect.call(input, "getKey", name);
        if (key == null || ((Integer) Reflect.call(key, "getValue")) == -1 && !r.keyName().equals("NONE")) {
            ModLoader.log("mod " + r.modId() + " key " + r.id() + ": the game has no key " + name + ", left unbound");
            return input.getField("UNKNOWN").get(null);
        }
        return key;
    }

    /** Hook {@code client_language}: {@code language} is the new {@code ClientLanguage}; adds the mod key names. */
    void patchLanguage(Object language) {
        if (translations.isEmpty()) {
            return;
        }
        try {
            Field storage = language.getClass().getDeclaredField("storage");
            storage.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> old = (Map<String, String>) storage.get(language);
            Map<String, String> merged = new HashMap<>(old);
            translations.forEach(merged::putIfAbsent);
            storage.set(language, merged);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not add mod key names to the language (Controls shows raw keys): " + e);
        }
    }

    /** Every client tick: runs the callback of each key pressed since the last tick. */
    void poll(Client client) {
        for (Map.Entry<Registered, Object> e : mappings.entrySet()) {
            for (int n = 0; n < 8 && Boolean.TRUE.equals(GameAccess.unchecked("KeyMapping.consumeClick",
                    () -> Reflect.call(e.getValue(), "consumeClick"))); n++) {
                try {
                    e.getKey().onPressed().accept(client);
                } catch (Throwable t) {
                    System.err.println("[arbor] mod " + e.getKey().modId() + " failed in key " + e.getKey().id() + ": " + t);
                }
            }
        }
    }
}
