package net.minecraft.core.registries;

/** Test stand-in (not game code): {@code BuiltInRegistries.BLOCK} with {@code getKey(Object)}; every block is a trapdoor. */
public final class BuiltInRegistries {
    public static final Registry BLOCK = new Registry();
    /** {@code BuiltInRegistries.MENU}: every menu is a chest. */
    public static final Registry MENU = new Registry() {
        @Override public String getKey(Object type) {
            return "minecraft:generic_9x3";
        }
    };

    private BuiltInRegistries() {}

    /** Registry stand-in. */
    public static class Registry {
        public String getKey(Object block) {
            return "minecraft:oak_trapdoor";
        }
    }
}
