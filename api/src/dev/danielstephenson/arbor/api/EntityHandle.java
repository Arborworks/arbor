package dev.danielstephenson.arbor.api;

import java.util.Optional;
import java.util.Set;

/**
 * A live, mutable view of one entity (a pet, a mob, a minecart, a player). Get one from
 * {@link Server#entity(java.util.UUID)}, {@link Server#entitiesNear(Location, double)} or
 * {@link Server#spawn(String, Location)}. It is an {@link EntityRef}, so it works anywhere one does.
 * Call it on the server thread. After the entity is removed or unloaded {@link #alive()} is false
 * and the mutators have no lasting effect; look it up again by uuid instead of keeping the handle.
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

    void setInvulnerable(boolean invulnerable);

    /** A copy of the scoreboard tags ({@code /tag}). */
    Set<String> tags();

    /** True if the tag was added (false if it was there already). */
    boolean addTag(String tag);

    /** True if the tag was there and is removed. */
    boolean removeTag(String tag);

    default boolean hasTag(String tag) {
        return tags().contains(tag);
    }
}
