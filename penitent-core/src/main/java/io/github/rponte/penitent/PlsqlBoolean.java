package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * How a Java {@code boolean} or {@code Boolean} is held in Oracle, for a schema that keeps flags as text or numbers. It
 * applies to an attribute or a column, to a routine's or a block's parameter and, on a method of a package interface,
 * to the return value.
 *
 * <p><b>The literals.</b> Without the annotation, or with a literal left out, the type in the dictionary decides:
 * <ul>
 * <li>a text, {@code VARCHAR2}, {@code CHAR}, {@code NCHAR}, {@code NVARCHAR2}, {@code CLOB} or {@code NCLOB}, uses
 * {@code Y} and {@code N};</li>
 * <li>a number, {@code NUMBER}, {@code INTEGER}, {@code PLS_INTEGER}, {@code BINARY_INTEGER} or {@code FLOAT}, uses
 * {@code 1} and {@code 0}; a literal declared for it must be a number, or {@code validate} and the first call refuse
 * it, and is compared as one: {@code "1.0"} is {@code 1};</li>
 * <li>a {@code BOOLEAN} has no literals, and only {@link #nullAs()} applies to it.</li>
 * </ul>
 * A collection's element follows its own type, as an attribute does. Drivers before 23 send each element of a
 * collection of {@code BOOLEAN} that is not null as {@code TRUE}, so sending one is refused with them.
 *
 * <p><b>Reading</b> compares a text ignoring case and the blanks around it, so that {@code 's'} and {@code ' S '} are
 * {@code S}; a value that is neither literal is an error, as hiding invalid data as {@code false} would be worse.
 * {@code NULL} is {@code null}, and an error into a primitive {@code boolean}, unless {@link #nullAs()} says otherwise.
 *
 * <p><b>Writing</b> sends the literal as declared, and a {@code null} as {@code NULL}. Nothing can check it: without
 * the annotation, a database that expects {@code S} receives {@code Y}.
 *
 * <pre>{@code
 * // 'S' or 'N', NULL read as false
 * @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
 * boolean active;
 * }</pre>
 */
@Retention(RUNTIME)
@Target({ FIELD, METHOD, PARAMETER, RECORD_COMPONENT })
public @interface PlsqlBoolean {

	/** The literal of {@code true}; left out, the type's: {@code Y} for a text, {@code 1} for a number. */
	String trueValue() default "";

	/** The literal of {@code false}; left out, the type's: {@code N} for a text, {@code 0} for a number. */
	String falseValue() default "";

	/**
	 * What a {@code NULL} reads as: {@code null} by default, and an error into a primitive {@code boolean}, keeping
	 * "not given" apart from {@code false}; or {@code false} or {@code true}, for a legacy flag whose {@code NULL}
	 * means one of them. It changes reading only: a {@code false} is still written as {@link #falseValue()}, and a
	 * {@code null} as {@code NULL}. A value that is neither literal is still an error.
	 */
	NullAs nullAs() default NullAs.NULL;

	/** What a {@code NULL} flag reads as. */
	enum NullAs {
		/** {@code null}; an error into a primitive {@code boolean}. */
		NULL,
		/** {@code false}. */
		FALSE,
		/** {@code true}. */
		TRUE
	}
}
