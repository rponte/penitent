package io.github.rponte.penitent.integration;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;

/**
 * A test class that changes the database for every session while it runs, as {@code ALTER SYSTEM} does, or whose
 * measurements another session's work would change (#713). The tests of another module, running on the same database
 * at once, would fail or measure wrong: such a run leaves these classes out, with
 * {@code -DexcludedGroups=instance-wide}, and runs them alone afterwards, with {@code -Dgroups=instance-wide}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Tag("instance-wide")
@interface InstanceWide {
}
