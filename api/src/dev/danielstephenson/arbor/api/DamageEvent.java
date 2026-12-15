package dev.danielstephenson.arbor.api;

/**
 * A living entity (player or mob) is about to take damage, before armor, absorption or any change.
 * {@code amount} is the damage as the game received it (after difficulty scaling for players);
 * {@code damageType} is the damage type id ({@code minecraft:generic}, {@code minecraft:fall}, ...).
 * {@link #cancel()} makes the game treat the hit as refused: no health change, no knockback, no
 * hurt effects. {@link #attacker()} is the entity responsible (the shooter of an arrow, the player
 * who swung), {@link #directAttacker()} the entity that dealt the hit (the arrow itself); for a melee
 * hit both are the same entity. Both are empty for environmental damage (fall, fire, void, ...).
 *
 * @since 0.1.0
 */
public interface DamageEvent extends Cancellable {
    EntityRef entity();

    float amount();

    String damageType();

    /** The entity responsible for the damage ({@code DamageSource.getEntity}), if any. */
    default java.util.Optional<EntityRef> attacker() {
        return java.util.Optional.empty();
    }

    /** The entity that directly dealt the damage ({@code DamageSource.getDirectEntity}), if any. */
    default java.util.Optional<EntityRef> directAttacker() {
        return java.util.Optional.empty();
    }
}
