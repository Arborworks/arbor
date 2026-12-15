package dev.danielstephenson.arbor.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Decides permission nodes, in place of Arbor's default (operator level plus
 * {@code config/arbor-permissions.properties}). A permissions mod offers one through Java's ServiceLoader: list the
 * implementation (public, with a public no-argument constructor) in
 * {@code META-INF/services/dev.danielstephenson.arbor.api.PermissionProvider} in the mod jar. Providers are asked in
 * jar order; the first answer wins. Operators are not special to a provider: it sees every check.
 * An exception counts as "no opinion" and is logged once.
 *
 * @since 0.7.0
 */
public interface PermissionProvider {
    /**
     * Whether the player has the node: {@code Optional.of(true)} or {@code Optional.of(false)} decides it,
     * {@code Optional.empty()} leaves it to the next provider and then to Arbor's default.
     *
     * @param defaultLevel the operator level the node defaults to (0 to 4), for providers that want it
     */
    Optional<Boolean> check(UUID playerId, String playerName, String node, int defaultLevel);
}
