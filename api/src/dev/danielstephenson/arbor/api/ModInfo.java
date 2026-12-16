package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Read-only description of a mod, from its {@code arbor-mod.properties} (see docs/mod-metadata.md).
 * A mod without one still gets a record: its {@link ArborMod#id()}, version {@code "unknown"} and no
 * dependencies.
 *
 * @param requiresArbor the lowest Arbor API version the mod needs ({@code null} = any)
 * @since 0.2.0
 */
public record ModInfo(String id, String version, String name, String description, List<String> authors,
                      String requiresArbor, List<ModDependency> depends, List<ModDependency> optionalDepends) {
}
