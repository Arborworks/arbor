package dev.danielstephenson.arbor.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks API that is not covered by semantic versioning: it may change or go away in any release, including a patch
 * release, without a deprecation period. The 1.0 freeze does not include it (docs/versioning.md, "What is
 * experimental"). A mod that uses it should say so to its users and be rebuilt and retested for every Arbor release.
 * Today this is the real registries behind {@code experimental=registries}: {@link Content#registerItem},
 * {@link Content#registerBlock}, {@link BlockSpec} and {@link BlockHandle}.
 *
 * @since 0.8.0
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Experimental {
}
