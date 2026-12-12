package io.github.rponte.penitent.mock;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;

/**
 * A test, or a class of them, that needs Spring on the classpath. The Surefire execution {@code without-spring} runs
 * the module's tests with Spring off the classpath, as in a project without it, and leaves these out by their tag,
 * also when a run names its tests with {@code -Dtest}, which replaces the execution's own list of classes.
 */
@Target({ ElementType.TYPE, ElementType.METHOD })
@Retention(RetentionPolicy.RUNTIME)
@Tag("spring")
public @interface UsesSpring {
}
