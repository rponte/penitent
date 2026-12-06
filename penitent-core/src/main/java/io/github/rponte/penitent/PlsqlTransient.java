package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * A property, or a block's parameter, of the application's own, which neither comes from the database nor goes to it:
 * a derived getter, as {@code getDisplayName()}, a field the application keeps for itself, or a parameter the block
 * does not use.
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
 * <p>On a parameter of a {@link PlsqlBlock} method, it says the block is meant to leave the parameter out: one the
 * block does not use yet, or no longer uses while callers still pass it. Every other parameter must have its
 * {@code :name} in the block, or the method is refused, by {@link PlsqlPackages#validate} and before its first call:
 * its value would be dropped without a word, as when the placeholder is forgotten, or written only in a comment or a
 * string literal (#352).
 *
 * <pre>{@code
 * @PlsqlBlock("begin select name into :result from customers where id = :id; end;")
 * String nameOf(long id, @PlsqlTransient Locale locale);
 * }</pre>
 *
 * <p>Its value reaches nothing and its type is not checked, so it needs neither a name in the class file nor a type
 * Penitent carries. A {@code @PlsqlTransient} parameter that the block uses is refused, and so is one with
 * {@link PlsqlParam}, {@link PlsqlType} or another of the library's annotations, which would say something of a value
 * that goes nowhere. A routine's call passes every parameter of the method, so on a routine's method it is refused.
 *
 * @see PlsqlIgnoreAttributes for the other side, an attribute of the database the class does not map
 */
@Retention(RUNTIME)
@Target({ FIELD, METHOD, RECORD_COMPONENT, PARAMETER })
public @interface PlsqlTransient {
}
