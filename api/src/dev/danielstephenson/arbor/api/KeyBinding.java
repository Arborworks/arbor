package dev.danielstephenson.arbor.api;

/**
 * A key a mod registered with {@link ClientEvents#registerKey}. Players can rebind it in Controls.
 *
 * @since 0.1.0
 */
public interface KeyBinding {
    /** The id the mod gave it. */
    String id();

    /** True while the player holds the key down (whatever it is bound to now). */
    boolean isDown();
}
