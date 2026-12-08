package net.minecraft.core.registries;

/** Test stand-in (not game code): {@code BuiltInRegistries.BLOCK} with {@code getKey(Object)}; every block is a trapdoor. */
public final class BuiltInRegistries {
    public static final Registry BLOCK = new Registry();

    private BuiltInRegistries() {}

    /** Registry stand-in. */
    public static final class Registry {
        public String getKey(Object block) {
            return "minecraft:oak_trapdoor";
        }
    }
}
