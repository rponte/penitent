package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An anonymous PL/SQL block, for whatever does not have a {@code package.routine} shape.
 *
 * <p>The typical case is an object type <i>member method</i>: {@code Period_t.is_valid()} does not
 * show up in {@code ALL_ARGUMENTS} as a callable routine, and can only be invoked on an instance,
 * inside a block.
 *
 * <p>Here the library's rule is deliberately inverted: <b>a block has no signature in
 * the dictionary</b>, so there is nothing to check it against and nothing to derive. Whatever the dictionary
 * would say, the annotation has to say, hence {@link #resultType()}. For a routine, the database is
 * the source of truth; for a block, the author is.
 *
 * <p>Parameters go in by <b>name</b>, with {@code :name} matching the Java parameter name, or its
 * {@link PlsqlParam}, and the return value comes out through {@code :result}:
 *
 * <pre>{@code
 * @PlsqlBlock("""
 *         declare
 *           p Period_t;
 *         begin
 *           p := new Period_t(:startDate, :endDate);
 *           :result := p.is_valid();
 *         end;
 *         """)
 * boolean isValid(LocalDate startDate, LocalDate endDate);
 * }</pre>
 *
 * <p>Every parameter must have its {@code :name} in the block, as every {@code :name} its parameter: one that no
 * placeholder uses, outside comments and string literals, is refused, by {@link PlsqlPackages#validate} and before
 * the first call, since its value would be dropped without a word. A parameter the block is meant to leave out, as
 * one it does not use yet, is marked {@link PlsqlTransient}.
 *
 * <p>Outputs besides {@code :result} are {@link PlsqlOut} parameters, each at a single placeholder, which the block
 * writes. An empty one is an {@code OUT}, and one made with {@link PlsqlOut#of(Object)} an {@code IN OUT}, its value
 * sent at the same placeholder:
 *
 * <pre>{@code
 * @PlsqlBlock("begin select name, born_on into :name, :bornOn from customers where id = :id; end;")
 * void profileOf(long id, PlsqlOut<String> name, PlsqlOut<LocalDate> bornOn);
 * }</pre>
 *
 * <p>Its type is declared as for {@code :result}: {@link PlsqlType} names a composite or a collection, and a cursor is
 * a {@code PlsqlOut<List<T>>} the block opens with {@code OPEN :name FOR}, or that {@code @PlsqlType("SYS_REFCURSOR")}
 * names; a cursor and an {@code INDEX BY} are read, never sent. A placeholder of a {@code PlsqlOut} used more than once
 * is refused, by {@link PlsqlPackages#validate} and before the first call: each occurrence is a bind of its own, and the
 * driver cannot bind one name twice. Read the input from another parameter instead, as in
 * {@code :total := :amount * 1.1}. A block that reaches into an output, a {@code PlsqlOut} or {@code :result}, with a
 * field or an element, as in {@code :v.origin := 'SP'} or {@code :v(1)}, is refused the same way: Oracle does not carry
 * it back. Assign the output whole, or hand it to a routine; a method called as a statement of its own, as in
 * {@code :v.extend;}, and a field of an element, as in {@code :v(1).street := 'x'}, are carried back, and allowed. A
 * block that writes into an input, a parameter that is not a {@code PlsqlOut}, as in {@code :x := 5} or
 * {@code select ... into :x}, is refused too: an input is bound {@code IN} only, and the write goes nowhere. If the
 * call fails, every {@code PlsqlOut} keeps its value.
 *
 * <p>A Java {@code boolean}, as a parameter or in {@code :result}, is a PL/SQL {@code BOOLEAN}.
 * For a literal, annotate the parameter with {@link PlsqlBoolean} or, for {@code :result}, the
 * method.
 *
 * <p>A composite or collection parameter declares its Oracle type with {@link PlsqlType}, on the
 * parameter or, for a composite, on its class. A scalar may declare its own, as {@code VARCHAR2(10)}, to be checked,
 * registered and read by it, as a routine's parameter of that type is; without one, it goes by its Java type.
 *
 * <p>A {@link io.github.rponte.penitent.json.PlsqlJson}, as a parameter or in {@code :result}, is Oracle's
 * {@code JSON} type, from 21c on, with driver 21 or later; elsewhere it is refused before the call. A {@code Map} says
 * nothing of its Oracle type, and is refused before the call unless a converter says what it is: for a JSON document,
 * declare a {@code String} with its text, and convert it in the block.
 *
 * <p>PL/SQL's {@code :=} is not mistaken for a placeholder, because a placeholder requires a letter
 * or {@code _} after the colon. Neither is a {@code :} inside a string literal (including
 * {@code q'[...]'}), a comment or a quoted identifier.
 */
@Retention(RUNTIME)
@Target(METHOD)
public @interface PlsqlBlock {

	/** The block, with {@code :name} for the parameters and {@code :result} for the return value. */
	String value();

	/**
	 * The Oracle name of the type of {@code :result}, when it is a composite type or a collection, or, for a scalar,
	 * the type the block holds it in, as {@code CLOB}: the block has no dictionary entry to take it from. It is one of {@code TYPE}, {@code PACKAGE.RECORD} or
	 * {@code TABLE%ROWTYPE}, resolved in the session's schema, and the dictionary says whether it is a
	 * collection, which becomes a {@code List<T>}.
	 *
	 * <p>Without it, a composite {@code :result} takes its type from {@link PlsqlType} on its class, as a parameter
	 * does; with both, they must name the same type. A composite with neither is a {@link PlsqlMappingException},
	 * before the call.
	 *
	 * <p>A scalar type, spelled as PL/SQL spells it, as {@code CLOB} or {@code NVARCHAR2(10)}, registers and reads a
	 * scalar {@code :result} by it, in place of its Java type: a {@code CLOB} past 32,767 bytes, a national text. See
	 * {@link PlsqlType}.
	 *
	 * <p>{@code SYS_REFCURSOR} makes {@code :result} a cursor, read as for a routine. A block that
	 * opens it, with {@code OPEN :result FOR}, does not need to say so. A {@code List} without either
	 * is a {@link PlsqlMappingException}: nothing would tell which collection it is.
	 */
	String resultType() default "";
}
