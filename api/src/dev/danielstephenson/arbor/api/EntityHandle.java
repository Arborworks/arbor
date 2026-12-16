package dev.danielstephenson.arbor.api;

import java.util.Optional;
import java.util.Set;

/**
 * A live, mutable view of one entity (a pet, a mob, a minecart, a player). Get one from
 * {@link Server#entity(java.util.UUID)}, {@link Server#entitiesNear(Location, double)} or
 * {@link Server#spawn(String, Location)}. It is an {@link EntityRef}, so it works anywhere one does.
 * Call it on the server thread. After the entity is removed or unloaded {@link #alive()} is false
 * and the mutators have no lasting effect; look it up again by uuid instead of keeping the handle.
 *
 * @since 0.5.0
 */
public interface EntityHandle extends EntityRef {
    /** Where the entity is now (dimension, coordinates, yaw and pitch). */
    Location location();

    /** False once the entity has died or been removed ({@code Entity.isAlive}). */
    boolean alive();

    /**
     * Moves the entity to the location, in any dimension (the game's own entity teleport).
     * False if the dimension is unknown or the game refused.
     */
    boolean teleport(Location to);

    /** The custom (name tag) name as plain text, or empty when there is none. */
    Optional<String> customName();

    /** Sets the custom name (plain text) and makes it visible above the entity. */
    void setCustomName(String name);

    /** Removes the custom name and hides it. */
    void clearCustomName();

    /** Whether the custom name shows above the entity even when it is not looked at. */
    boolean customNameVisible();

    /** Shows the custom name above the entity at all times (true) or only when looked at (false). Writes vanilla entity data. */
    void setCustomNameVisible(boolean visible);

    /**
     * Whether the entity is kept from despawning. Only mobs ({@code Mob}) can be persistent;
     * every other entity type already stays loaded and gives false here.
     */
    boolean persistent();

    /**
     * Keeps a mob from despawning (true) or lets it despawn again (false). Returns false, and does
     * nothing, for an entity that is not a mob (those do not despawn on their own anyway).
     */
    boolean setPersistent(boolean persistent);

    /** Whether the mob thinks and moves; true for entities that are not mobs (they have no AI switch). */
    boolean aiEnabled();

    /** Turns a mob's AI off or on ({@code Mob.setNoAi}). False, and nothing happens, for a non-mob. */
    boolean setAiEnabled(boolean enabled);

    /** True when damage is ignored ({@code Entity.isPermanentlyInvulnerable}, the same flag as the NBT {@code Invulnerable}). */
    boolean invulnerable();

    /** Makes the entity ignore damage (true) or not. Writes the vanilla {@code Invulnerable} flag, which stays in the world if the mod is removed: undo it when the mod lets go of the entity. */
    void setInvulnerable(boolean invulnerable);

    /** A copy of the scoreboard tags ({@code /tag}). */
    Set<String> tags();

    /** True if the tag was added (false if it was there already). */
    boolean addTag(String tag);

    /** True if the tag was there and is removed. */
    boolean removeTag(String tag);

    /** True when {@link #tags()} contains the tag. */
    default boolean hasTag(String tag) {
        return tags().contains(tag);
    }

    // ---- movement and item entities (needs Arbor 0.8.0 or later) ----

    /**
     * The entity's velocity in blocks per tick ({@code Entity.getDeltaMovement}).
     *
     * @since 0.8.0
     */
    default Vec3 velocity() {
        throw new UnsupportedOperationException("entity velocity needs Arbor 0.8.0 or later");
    }

    /**
     * Sets the velocity (blocks per tick) and tells the clients that track the entity, so a client that predicts
     * the entity's movement uses it at once. Call it every tick to keep an entity moving against friction: the
     * game multiplies the velocity by a friction factor each tick, and the entity moves by what is set at the
     * start of the tick. A player is pushed by the velocity packet like by knockback.
     *
     * @since 0.8.0
     */
    default void setVelocity(Vec3 velocity) {
        throw new UnsupportedOperationException("entity velocity needs Arbor 0.8.0 or later");
    }

    /**
     * True when the entity stands on something ({@code Entity.onGround}).
     *
     * @since 0.8.0
     */
    default boolean onGround() {
        throw new UnsupportedOperationException("entity ground state needs Arbor 0.8.0 or later");
    }

    /**
     * Ticks since the entity was added to the world ({@code Entity.tickCount}).
     *
     * @since 0.8.0
     */
    default int ageTicks() {
        throw new UnsupportedOperationException("entity age needs Arbor 0.8.0 or later");
    }

    /**
     * The stack of a dropped item entity ({@code minecraft:item}), with its Arbor virtual id when it has one;
     * empty for every other entity.
     */
    default java.util.Optional<ItemView> itemStack() {
        throw new UnsupportedOperationException("item entity stacks need Arbor 0.8.0 or later");
    }

    /**
     * Pushes a dropped item's despawn time far out ({@code ItemEntity.setExtendedLifetime}: about 27 minutes
     * from now instead of 5), so an item that is being carried does not despawn. The age is a vanilla value
     * the game saves as it always does. False for every other entity.
     *
     * @since 0.8.0
     */
    default boolean extendItemLifetime() {
        throw new UnsupportedOperationException("item lifetime needs Arbor 0.8.0 or later");
    }

    /**
     * Removes the entity from the world without drops or death effects ({@code Entity.discard}).
     *
     * @since 0.8.0
     */
    default void remove() {
        throw new UnsupportedOperationException("entity removal needs Arbor 0.8.0 or later");
    }

    // ---- pets AI pack (needs Arbor 0.8.0 or later) ----

    /**
     * Walks the mob to a place with its own navigation ({@code Mob.getNavigation().moveTo}): the same path finding
     * and speed rules the game's goals use, so it walks round obstacles, swims or flies as its type does. Returns
     * true when a path was found and the walk started; false for an entity that is not a mob, a location in another
     * dimension, or no path. {@code speed} is the game's speed modifier (1.0 = the mob's normal walk). The mob keeps
     * walking by itself; its own AI goals may replace the path, so call it again from a timer to keep it going.
     *
     * @since 0.8.0
     */
    default boolean moveTo(Location to, double speed) {
        throw new UnsupportedOperationException("entity pathfinding needs Arbor 0.8.0 or later");
    }

    /**
     * Stops a walk started by {@link #moveTo} ({@code PathNavigation.stop}). False for an entity that is not a mob.
     *
     * @since 0.8.0
     */
    default boolean stopMoving() {
        throw new UnsupportedOperationException("entity pathfinding needs Arbor 0.8.0 or later");
    }

    /**
     * True while the mob's navigation has a path it is following ({@code PathNavigation.isInProgress}).
     *
     * @since 0.8.0
     */
    default boolean moving() {
        throw new UnsupportedOperationException("entity pathfinding needs Arbor 0.8.0 or later");
    }

    /** True for the game's tameable mobs (wolf, cat, parrot): the ones with an owner and a sitting state. */
    default boolean tameable() {
        throw new UnsupportedOperationException("tameable mobs need Arbor 0.8.0 or later");
    }

    /** The owner's uuid of a tameable mob; empty when it has none or is not tameable. */
    default Optional<java.util.UUID> ownerId() {
        throw new UnsupportedOperationException("tameable mobs need Arbor 0.8.0 or later");
    }

    /**
     * Sets (or, with null, clears) the owner of a tameable mob and its tame flag to match, through the game's own
     * fields. False for a mob that is not tameable. <b>This is vanilla data</b>: the game saves the owner and the
     * sitting flag itself, so a world keeps them (and they work) with Arbor removed.
     */
    default boolean setOwner(java.util.UUID owner) {
        throw new UnsupportedOperationException("tameable mobs need Arbor 0.8.0 or later");
    }

    /** Whether a tameable mob is told to sit ({@code TamableAnimal.isOrderedToSit}); false when it is not tameable. */
    default boolean sitting() {
        throw new UnsupportedOperationException("tameable mobs need Arbor 0.8.0 or later");
    }

    /**
     * Tells a tameable mob to sit or stand (the ordered-to-sit flag and the sitting pose, as the game does when a
     * player toggles it; the game's own goals keep a tame, sitting mob in place). Vanilla data, saved by the game.
     * False for a mob that is not tameable.
     */
    default boolean setSitting(boolean sitting) {
        throw new UnsupportedOperationException("tameable mobs need Arbor 0.8.0 or later");
    }
}
