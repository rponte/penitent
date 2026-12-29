package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Binds a Java type to an Oracle composite type: an OBJECT, a package RECORD ({@code PACKAGE.RECORD})
 * or a table's {@code TABLE%ROWTYPE}. On a {@link PlsqlBlock} parameter, it may also name a collection, or a scalar's
 * type, as {@code VARCHAR2(10)}, which then checks, registers and reads the value.
 *
 * <p>Attributes match by <b>name</b>, not by position, and that is a requirement, not a preference:
 * the order of the Java fields often differs from the order of the type's attributes, and matching by
 * position would silently swap values between attributes of the same type.
 *
 * <p>It works for a {@code record} (components) and for a JavaBean (getters/setters). The convention
 * is camelCase→SNAKE_CASE; whatever deviates from it gets {@link PlsqlAttr}.
 *
 * <p>For a routine it is optional: the dictionary already says which type each parameter is, and the
 * annotation only has to agree with it. Any name PL/SQL resolves to that type agrees: through a private
 * or public synonym, or with its schema, as {@code OTHER.ADDRESS_T}, {@code OTHER.PKG.RECORD_T} or
 * {@code OTHER.TABLE%ROWTYPE}. A name of another type, or of none, is a {@link PlsqlMappingException}
 * naming both. For a {@link PlsqlBlock}, which has no signature in the
 * dictionary, it is how a parameter says its Oracle type, and then it may also go on the
 * <b>parameter</b>, which is the only place for a collection:
 *
 * <pre>{@code
 * @PlsqlBlock("declare l NAME_LIST_T := :names; begin :result := l.count; end;")
 * int count(@PlsqlType("NAME_LIST_T") List<String> names);
 * }</pre>
 *
 * <p>On a routine's parameter, or a {@link PlsqlOut}'s, it chooses between versions of an overloaded
 * routine that differ only in a collection or a composite, which the Java type cannot tell apart, as
 * {@code DBMS_OUTPUT.GET_LINES}'s: only the versions whose argument is that type fit, and a type no
 * version takes is refused, naming the versions there are. Where the routine is not overloaded, it
 * must name the argument's type, as the class's must:
 *
 * <pre>{@code
 * void getLines(@PlsqlType("DBMSOUTPUT_LINESARRAY") PlsqlOut<List<String>> lines, PlsqlOut<Integer> numlines);
 * }</pre>
 *
 * <p>A composite whose class also has one is the type both name: they must agree.
 *
 * <p>A composite parameter may take it from its class instead, and so may a block's composite {@code :result} that
 * declares no {@link PlsqlBlock#resultType()}. Without either, a composite or collection parameter of a block, or its
 * composite {@code :result}, is a {@link PlsqlMappingException}, before the call.
 *
 * <p>On a block's scalar parameter, it may name a scalar type, spelled as PL/SQL spells it, as
 * {@code VARCHAR2(10 CHAR)}, {@code NVARCHAR2(5)}, {@code RAW(16)}, {@code PLS_INTEGER}, {@code BINARY_DOUBLE} or
 * {@code CLOB}. The value is then checked as a routine's parameter of that type is, and its declared length too, a
 * text's or a {@code RAW}'s, as an attribute's; an output is registered and read by it. Without it, a block's scalar
 * goes by its Java type, unchecked by any Oracle type:
 *
 * <pre>{@code
 * @PlsqlBlock("declare v_note varchar2(10) := :note; begin :result := upper(v_note); end;")
 * String shout(@PlsqlType("VARCHAR2(10)") String note);
 * }</pre>
 */
@Retention(RUNTIME)
@Target({ TYPE, PARAMETER })
public @interface PlsqlType {

	/**
	 * Name of the type in Oracle: {@code TYPE}, {@code PACKAGE.RECORD} or {@code TABLE%ROWTYPE}, an OBJECT, RECORD
	 * or collection, with its schema or without; or, on a block's scalar, a scalar type, as {@code VARCHAR2(10)}. It is resolved as PL/SQL resolves it, from the session's schema,
	 * through a private or public synonym. As in SQL, an unquoted name is read in upper case, and one in double quotes
	 * keeps its case.
	 */
	String value();
}
