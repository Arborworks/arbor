package dev.danielstephenson.arbor.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What a {@link Model} is made of: named {@link ModelPart}s (the names are how {@link Model#setPart} finds them).
 * At most {@link #MAX_PARTS}; names are lowercase {@code a-z 0-9 _ -}, 1 to 32 characters.
 *
 * @since 0.8.0
 */
public final class ModelSpec {
    public static final int MAX_PARTS = 32;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final Map<String, ModelPart> parts;

    private ModelSpec(Map<String, ModelPart> parts) {
        this.parts = Collections.unmodifiableMap(parts);
    }

    /** The parts in the order they were added. */
    public Map<String, ModelPart> parts() {
        return parts;
    }

    /** True when {@code name} is a legal part name. */
    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Collects parts; {@link #build()} checks the count. */
    public static final class Builder {
        private final Map<String, ModelPart> parts = new LinkedHashMap<>();

        public Builder part(String name, ModelPart part) {
            if (!validName(name)) {
                throw new IllegalArgumentException("part names are 1-32 characters of a-z 0-9 _ -: " + name);
            }
            if (part == null) {
                throw new IllegalArgumentException("part is null");
            }
            if (parts.size() >= MAX_PARTS && !parts.containsKey(name)) {
                throw new IllegalStateException("a model has at most " + MAX_PARTS + " parts");
            }
            parts.put(name, part);
            return this;
        }

        public ModelSpec build() {
            if (parts.isEmpty()) {
                throw new IllegalArgumentException("a model needs at least one part");
            }
            return new ModelSpec(new LinkedHashMap<>(parts));
        }
    }
}
