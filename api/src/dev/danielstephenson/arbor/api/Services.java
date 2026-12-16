package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * Services one mod offers another. The API type lives in the providing mod's jar; a dependent mod
 * (one that lists it in {@code depends}) compiles against that jar and looks the service up. All mods
 * share one class loader, so the type is the same class on both sides.
 *
 * @since 0.2.0
 */
public interface Services {
    /** Offers {@code impl} as the implementation of {@code api}; one provider per type (a second throws). */
    <T> void provide(Class<T> api, T impl);

    /** The implementation another (or this) mod provided for {@code api}, if any. */
    <T> Optional<T> lookup(Class<T> api);
}
