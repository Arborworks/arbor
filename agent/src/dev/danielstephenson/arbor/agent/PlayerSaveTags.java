package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.PlayerSave;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * {@link PlayerSave} over an entity's scoreboard tags: the game saves them in the player file ({@code Tags}) with the
 * inventory, and a game without Arbor loads them as ordinary tags. One value is the tag
 * {@code arbor:<mod id>:<key>:<value>}. {@code set} adds the new tag before removing the old one, so on the one server
 * thread there is never a moment (and so never a save) with no value.
 */
final class PlayerSaveTags implements PlayerSave {
    /** The game calls the tags own methods, which a test can stand in for. */
    interface Tags {
        Set<String> all();
        boolean add(String tag);
        boolean remove(String tag);
    }

    static final int MAX_KEYS = 16;
    private static final Pattern KEY = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern VALUE = Pattern.compile("[A-Za-z0-9_.,+-]{0,200}");

    private final String prefix;
    private final Tags tags;
    private final java.util.function.BooleanSupplier flusher;

    PlayerSaveTags(String modId, Tags tags) {
        this(modId, tags, () -> false);
    }

    PlayerSaveTags(String modId, Tags tags, java.util.function.BooleanSupplier flusher) {
        this.flusher = flusher;
        if (modId == null || modId.isEmpty() || modId.indexOf(':') >= 0) {
            throw new IllegalArgumentException("mod id must be non-empty and have no ':' : " + modId);
        }
        this.prefix = "arbor:" + modId + ":";
        this.tags = tags;
    }

    @Override public boolean supported() { return true; }

    @Override public boolean flush() {
        try {
            return flusher.getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override public Optional<String> get(String key) {
        checkKey(key);
        String p = prefix + key + ":";
        for (String t : tags.all()) {
            if (t.startsWith(p)) {
                return Optional.of(t.substring(p.length()));
            }
        }
        return Optional.empty();
    }

    @Override public void set(String key, String value) {
        checkKey(key);
        if (value == null) {
            remove(key);
            return;
        }
        if (!VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("value must be 0-200 of A-Z a-z 0-9 _ . , + - : '" + value + "'");
        }
        String p = prefix + key + ":";
        Set<String> now = tags.all();
        if (!now.contains(p + value) && keys().size() >= MAX_KEYS && get(key).isEmpty()) {
            throw new IllegalArgumentException("at most " + MAX_KEYS + " keys per mod and player");
        }
        if (!tags.add(p + value) && !tags.all().contains(p + value)) {   // new first: never a moment with neither
            throw new IllegalStateException("the game refused the tag (too many tags on the player?)");
        }
        for (String t : now) {
            if (t.startsWith(p) && !t.equals(p + value)) {
                tags.remove(t);
            }
        }
    }

    @Override public void remove(String key) {
        checkKey(key);
        String p = prefix + key + ":";
        for (String t : tags.all()) {
            if (t.startsWith(p)) {
                tags.remove(t);
            }
        }
    }

    @Override public Set<String> keys() {
        Set<String> out = new TreeSet<>();
        for (String t : tags.all()) {
            if (t.startsWith(prefix)) {
                int i = t.indexOf(':', prefix.length());
                if (i > 0) {
                    out.add(t.substring(prefix.length(), i));
                }
            }
        }
        return out;
    }

    private static void checkKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("key must be 1-32 of a-z 0-9 _ - : '" + key + "'");
        }
    }
}
