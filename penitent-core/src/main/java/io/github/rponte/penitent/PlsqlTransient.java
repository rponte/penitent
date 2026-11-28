package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * A property of the application's own, which neither comes from the database nor goes to it: a derived getter, as
 * {@code getDisplayName()}, or a field the application keeps for itself.
 *
 * <p>Every property of a record or a JavaBean mapped to an OBJECT, a RECORD, a {@code %ROWTYPE} or a cursor's row
 * must have its attribute, or column, in the database: one that has none is an error, since reading it would give
 * {@code null} as if the database had sent one, and writing it would drop the value the application set, without a
 * word, as after the attribute was dropped or renamed (#189). This annotation says the property is not meant to have
 * one. Reading, the property is not set: a bean keeps its initial value, a record's component gets {@code null}, or
 * a primitive's default. Writing, it is not read.
 *
 * <p>It goes on the field, preferably, the getter or the setter, in one place only, or on a record's component; not
 * together with {@link PlsqlAttr}, which says the opposite. It does not make a property ahead of its attribute work,
 * as one mapping an attribute a later deploy adds: map it once the database has it.
 *
 * @see PlsqlIgnoreAttributes for the other side, an attribute of the database the class does not map
 */
@Retention(RUNTIME)
@Target({ FIELD, METHOD, RECORD_COMPONENT })
public @interface PlsqlTransient {
}
