package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Services;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Mod-to-mod services: one provider per API type, shared by every mod. */
final class ServiceRegistry {
    private record Provided(String modId, Object impl) {}

    private final Map<Class<?>, Provided> provided = new ConcurrentHashMap<>();

    /** The view one mod gets. */
    Services forMod(String modId) {
        return new Services() {
            @Override public <T> void provide(Class<T> api, T impl) {
                if (api == null || impl == null) {
                    throw new IllegalArgumentException("api and impl must not be null");
                }
                Provided prev = provided.putIfAbsent(api, new Provided(modId, impl));
                if (prev != null) {
                    throw new IllegalStateException(api.getName() + " is already provided by mod " + prev.modId());
                }
                ModLoader.log("mod " + modId + " provides service " + api.getName());
            }

            @Override public <T> Optional<T> lookup(Class<T> api) {
                Provided p = provided.get(api);
                return p == null ? Optional.empty() : Optional.of(api.cast(p.impl()));
            }
        };
    }

    /** A mod that failed to load takes its services with it. */
    void removeAll(String modId) {
        provided.values().removeIf(p -> p.modId().equals(modId));
    }
}
