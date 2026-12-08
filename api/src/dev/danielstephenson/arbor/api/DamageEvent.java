package dev.danielstephenson.arbor.api;

/**
 * A living entity (player or mob) is about to take damage, before armor, absorption or any change.
 * {@code amount} is the damage as the game received it (after difficulty scaling for players);
 * {@code damageType} is the damage type id ({@code minecraft:generic}, {@code minecraft:fall}, ...).
 * {@link #cancel()} makes the game treat the hit as refused: no health change, no knockback, no
 * hurt effects.
 */
public interface DamageEvent extends Cancellable {
    EntityRef entity();

    float amount();

    String damageType();
}
