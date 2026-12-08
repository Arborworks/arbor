package dev.danielstephenson.mclathe.api;

/**
 * A mod. Mods are found with {@link java.util.ServiceLoader}: list the implementing class in
 * {@code META-INF/services/dev.danielstephenson.mclathe.api.LatheMod} inside the mod jar, and put
 * the jar in the server's or client's {@code mods/} folder.
 */
public interface LatheMod {
    /** A short, unique id, used in log lines. */
    String id();

    /** Called once, before the game starts. Register event listeners here. */
    void onLoad(ModContext context);
}
