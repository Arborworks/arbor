package dev.danielstephenson.arbor.api;

/**
 * An entity is about to start riding another one: a player mounting a horse, boat or minecart, a mob taking a
 * vehicle. {@link #cancel()} makes the game answer "could not mount": nothing moves and nobody rides.
 * Fires for ordinary mounting ({@code Entity.startRiding(Entity)}). Forced mounting does not fire: the
 * {@code /ride} command, passengers coming back when a chunk loads, so cancelling
 * here never unseats a saved passenger. It can fire many times a second for a mob that keeps trying
 * (a skeleton and a boat); keep listeners cheap.
 *
 * @since 0.9.0
 */
public interface EntityMountEvent extends Cancellable {
    /** The one who would ride (a player, a villager, a zombie...). */
    EntityHandle rider();

    /** The one who would be ridden. */
    EntityHandle vehicle();

    /** The rider as a player, empty when a mob is mounting. */
    default java.util.Optional<Player> player() {
        return rider().player();
    }
}
