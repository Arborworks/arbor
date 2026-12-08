package net.minecraft.resources;

/** Test stand-in (not game code): {@code fromNamespaceAndPath} and {@code toLanguageKey(String)}. */
public final class Identifier {
    private final String namespace;
    private final String path;

    private Identifier(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    public static Identifier fromNamespaceAndPath(String namespace, String path) {
        return new Identifier(namespace, path);
    }

    public String toLanguageKey(String prefix) {
        return prefix + "." + namespace + "." + path.replace('/', '.');
    }
}
