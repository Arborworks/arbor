package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Location;
import java.util.Optional;
import java.util.UUID;

/**
 * Mob navigation and tameable-mob fields, by reflection (the pets AI pack). 26.3 names (javap on the server jar):
 * {@code Mob.getNavigation()}, {@code PathNavigation.moveTo(double, double, double, double)} / {@code stop()} /
 * {@code isInProgress()}, {@code TamableAnimal.getOwnerReference()} / {@code setOwnerReference(EntityReference)} /
 * {@code setTame(boolean, boolean)} / {@code isTame()} / {@code isOrderedToSit()} / {@code setOrderedToSit(boolean)} /
 * {@code setInSittingPose(boolean)}, {@code EntityReference.of(UUID)} / {@code getUUID()}.
 * The owner and sitting flags are the game's own saved fields; nothing here adds data to an entity.
 */
final class EntityAi {
    private static final String P = "net.minecraft.world.entity.";

    private EntityAi() {}

    private static boolean isA(Object entity, String simpleClass) {
        for (Class<?> c = entity.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(P + simpleClass)) {
                return true;
            }
        }
        return false;
    }

    static boolean isMob(Object entity) {
        return isA(entity, "Mob");
    }

    static boolean tameable(Object entity) {
        return isA(entity, "TamableAnimal");
    }

    // ---- navigation ----

    static boolean moveTo(Object entity, Location to, double speed) {
        if (to == null || !(speed > 0) || Double.isInfinite(speed)) {
            throw new IllegalArgumentException("moveTo needs a location and a speed above 0");
        }
        if (!isMob(entity) || !to.dimension().equals(GameAccess.location(entity).dimension())) {
            return false;
        }
        return GameAccess.unchecked("PathNavigation.moveTo", () -> Boolean.TRUE.equals(
                Reflect.call(Reflect.call(entity, "getNavigation"), "moveTo", to.x(), to.y(), to.z(), speed)));
    }

    static boolean stopMoving(Object entity) {
        if (!isMob(entity)) {
            return false;
        }
        GameAccess.unchecked("PathNavigation.stop", () -> Reflect.call(Reflect.call(entity, "getNavigation"), "stop"));
        return true;
    }

    static boolean moving(Object entity) {
        return isMob(entity) && GameAccess.unchecked("PathNavigation.isInProgress", () -> Boolean.TRUE.equals(
                Reflect.call(Reflect.call(entity, "getNavigation"), "isInProgress")));
    }

    // ---- tameable mobs ----

    static Optional<UUID> ownerId(Object entity) {
        if (!tameable(entity)) {
            return Optional.empty();
        }
        return GameAccess.unchecked("TamableAnimal.getOwnerReference", () -> {
            Object ref = Reflect.call(entity, "getOwnerReference");
            return ref == null ? Optional.<UUID>empty() : Optional.of((UUID) Reflect.call(ref, "getUUID"));
        });
    }

    static boolean setOwner(Object entity, UUID owner) {
        if (!tameable(entity)) {
            return false;
        }
        GameAccess.unchecked("TamableAnimal.setOwnerReference", () -> {
            Object ref = owner == null ? null : Reflect.call(Reflect.gameClass(entity, P + "EntityReference"), "of", owner);
            Reflect.call(entity, "setOwnerReference", ref);
            Reflect.call(entity, "setTame", owner != null, false);
            return null;
        });
        return true;
    }

    static boolean sitting(Object entity) {
        return tameable(entity) && GameAccess.unchecked("TamableAnimal.isOrderedToSit",
                () -> Boolean.TRUE.equals(Reflect.call(entity, "isOrderedToSit")));
    }

    static boolean setSitting(Object entity, boolean sit) {
        if (!tameable(entity)) {
            return false;
        }
        GameAccess.unchecked("TamableAnimal.setOrderedToSit", () -> {
            Reflect.call(entity, "setOrderedToSit", sit);
            Reflect.call(entity, "setInSittingPose", sit);
            return null;
        });
        return true;
    }
}
