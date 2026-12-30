package io.github.rponte.penitent.integration;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;

/**
 * A test class or method that changes the database for every session while it runs, as {@code ALTER SYSTEM} does, or
 * whose measurements another session's work would change, as the buffer gets that {@code V$SQL} counts, which a parse
 * after another session's DDL adds to (#713). The tests of another module, running on the same database at once,
 * would fail or measure wrong: such a run leaves them out, with {@code -DexcludedGroups=instance-wide}, and runs them
 * alone before, with {@code -Dgroups=instance-wide}, on the database as the core's tests alone find it.
 */
@Target({ ElementType.TYPE, ElementType.METHOD })
@Retention(RetentionPolicy.RUNTIME)
@Tag("instance-wide")
@interface InstanceWide {
}
