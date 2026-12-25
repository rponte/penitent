package io.github.rponte.penitent.internal.convert;

/**
 * An Oracle type's behavior, a class per family of scalar type, each owning the rules of its type (decision 0002,
 * #567). {@link OracleScalar} stays what it is, the description the dictionary or a cursor's metadata gives; a type is
 * resolved from it by {@link #of}, and holds it. Step 1 of the decision: what a type takes and refuses of a Java type,
 * with the refusals' texts as they were. The typed database value, its checks and its paths come with the next steps.
 */
public sealed interface OracleType permits OracleNumber, OracleBinaryFloat, OracleText, OracleClob, OracleRowid,
		OracleDate, OracleTimestamp, OracleTimestampTz, OracleIntervalDs, OracleIntervalYm, OracleRaw, OracleBlob,
		OracleBoolean, OracleJson, OracleOther {

	/** The description it was resolved from. */
	OracleScalar declared();

	/** As a message names it: "NUMBER(10,0)", "INTERVAL DAY(2) TO SECOND(6)". */
	default String shown() {
		return declared().shown();
	}

	/**
	 * Why this type refuses {@code javaType} going {@code direction}, whatever the value, as the text that follows
	 * "is" in a message; or {@code null} when it takes it.
	 */
	String refusal(Class<?> javaType, Direction direction);

	/**
	 * Why {@code javaType} would lose or invent a time zone with this type, without an error, or {@code null}: a date
	 * or a time with a time zone, or without one, which every path checks, both ways.
	 */
	default String timeZoneRefusal(Class<?> javaType) {
		return null;
	}

	/**
	 * {@code value} as it is sent to this type, where {@code where} names: converted where the type takes it so, a
	 * number's text to a number, an interval's text to a {@code Duration} or a {@code Period}, a whole number to a
	 * text; refused, naming {@code where}, where Oracle would change it or read it by the session. {@code null} for
	 * {@code null}, or for an empty text to a number or an interval, as Oracle takes it.
	 */
	Object sent(Object value, Where where);

	/**
	 * {@code value}, as encoded for the driver, checked against this type: a number within what a {@code NUMBER}
	 * holds, or exactly what a {@code BINARY_*} holds, a flag's literal included; a text or bytes within the declared
	 * length, and a text in the database's character set, which {@code session} gives. A refusal of the value alone
	 * is a {@link ScalarCodec.ConversionException}, for the path to frame with where the value is; one that names
	 * {@code where} goes as it is. As the path checks an attribute, a field and an element: a parameter has checks of
	 * its own.
	 */
	Object encoded(Object value, Where where, io.github.rponte.penitent.internal.dialect.Session session);

	/**
	 * As {@link #encoded(Object, Where, io.github.rponte.penitent.internal.dialect.Session)}, for the element at
	 * {@code index}, from 0, of {@code elements}: its {@code Where} made only if it is refused.
	 */
	Object encoded(Object value, Where.Elements elements, int index,
			io.github.rponte.penitent.internal.dialect.Session session);

	/**
	 * {@code value}, an attribute's or a field's, as the driver takes it into a {@code Struct}: sent, encoded with
	 * {@code flag}, the attribute's own boolean strategy, checked as encoded, then made what this type needs, a local
	 * time zone's bytes or a temporary LOB (#584). A refusal of the value alone is a
	 * {@link ScalarCodec.ConversionException}, for the path to frame with where the value is.
	 */
	Object toStructOrArray(Object value, Where where, BooleanStrategy flag,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection)
			throws java.sql.SQLException;

	/**
	 * {@code encoded}, the element at {@code index}, from 0, of {@code elements}, as the path encoded it with its own
	 * boolean form, checked as encoded, then made what this type needs in an {@code Array}, a local time zone's bytes
	 * or a temporary LOB (#586). The element's {@code Where} is made only if it is refused; a refusal of the value
	 * alone is a {@link ScalarCodec.ConversionException}, for the path to frame.
	 */
	Object forArray(Object encoded, Where.Elements elements, int index,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection)
			throws java.sql.SQLException;

	/**
	 * The JDBC type a parameter or a return value of this type is bound and registered with, as {@link SqlTypes#of}
	 * gives it for the type's name, kept once; {@link SqlTypes#NONE} for a type Penitent does not carry (#588).
	 */
	int sqlType();

	/**
	 * An {@code OUT}'s or a return value's value at {@code position}, as the driver gives it for {@code declared}, the
	 * Java type it becomes or a converter's database type (#596): {@code JSON} from its text, an {@code OUT}
	 * {@code CHAR}'s or {@code NCHAR}'s without the blanks PL/SQL padded it with, a {@code BOOLEAN}'s {@code NULL} told
	 * by {@code wasNull}. {@code out} for an {@code OUT} or an {@code IN OUT}, not a return value.
	 */
	Object read(java.sql.CallableStatement statement, int position, Class<?> declared, boolean out)
			throws java.sql.SQLException;

	/**
	 * A cursor's column at {@code column}, of the metadata's code {@code code}, as the driver gives it for
	 * {@code declared} (#598): a {@code JSON} column from its text, a {@code DATE} or a {@code TIMESTAMP} as a local
	 * date and time, not through the JVM's zone.
	 */
	Object read(java.sql.ResultSet rs, int column, Class<?> declared, int code) throws java.sql.SQLException;

	/**
	 * {@code raw}, the driver's value of this type, an {@code OUT}'s, a return value's, an attribute's or an
	 * element's or a cursor's column's, as Java receives it into {@code javaType} (#596).
	 */
	Object received(Object raw, Class<?> javaType, BooleanStrategy flag, java.sql.Connection connection);

	/**
	 * {@code bindable}, a parameter's value as encoded and checked, bound at {@code position}: with the type's own
	 * setter, or as the type, which an {@code IN OUT} is registered with (#204). {@code inOut} when the parameter is
	 * also an output (#510). {@code where} names the parameter, for a refusal of the driver's (#594). A carrier, a
	 * composite and a collection are bound by the path, before (#588).
	 */
	void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException;

	/**
	 * Whether the driver sends {@code bound} as a LOB, from 32,767 bytes, so that an {@code IN OUT}'s output must be
	 * registered as one, {@link #sentAsLobSqlType()} (#215).
	 */
	boolean sentAsLob(Object bound, io.github.rponte.penitent.internal.dialect.Session session);

	/** The JDBC type an {@code IN OUT} sent as a LOB is registered with: a {@code BLOB} for bytes, a {@code CLOB}. */
	int sentAsLobSqlType();

	/**
	 * {@code value}, a scalar parameter's as sent, not {@code null}, checked and encoded as it is bound (#592), in the
	 * order the path made the checks: {@code NaN} and the infinities, a {@code NUMBER}'s range, the encoding with a
	 * date's range, the temporary LOB, PL/SQL's 32,767 bytes, the database's character set. {@code flag} encodes a
	 * {@code Boolean}, which goes as its literal, a LOB's included (#511). Refused naming the parameter, each as it was.
	 */
	Object bindable(Object value, BooleanStrategy flag, Where.Parameter where,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection)
			throws java.sql.SQLException;

	/**
	 * A stub's scalar, as {@code penitent-test} writes it, never sent (#606): {@link #bindable}'s checks, in its
	 * order, without the temporary LOB nor PL/SQL's 32,767 (#605); {@code named} names it in a refusal.
	 */
	Object writable(Object value, BooleanStrategy flag, String named);

	/**
	 * The type {@code declared} is, by its family, made anew; a type no rule checks, as {@code XMLTYPE}, is
	 * {@link OracleOther}. Asked as a plan, a binding, a collection's or an argument's description, or a cursor's
	 * columns are made, each of which keeps it: no path asks it again for each value (#598).
	 */
	static OracleType of(OracleScalar declared) {
		if (declared.isBoolean()) {
			return new OracleBoolean(declared);
		}
		if (declared.isBinaryFloatingPoint()) {
			return new OracleBinaryFloat(declared);
		}
		if (declared.isNumber()) {
			return new OracleNumber(declared);
		}
		if (declared.isClob()) {
			return new OracleClob(declared);
		}
		if (declared.isText()) {
			return new OracleText(declared);
		}
		if (declared.isRowid()) {
			return new OracleRowid(declared);
		}
		if (declared.isDateTime()) {
			String type = declared.type().toUpperCase(java.util.Locale.ROOT);
			return type.contains(" WITH ") ? new OracleTimestampTz(declared)
					: type.startsWith("TIMESTAMP") ? new OracleTimestamp(declared) : new OracleDate(declared);
		}
		if (declared.isDayToSecond()) {
			return new OracleIntervalDs(declared);
		}
		if (declared.isYearToMonth()) {
			return new OracleIntervalYm(declared);
		}
		if (declared.isRaw()) {
			return new OracleRaw(declared);
		}
		if (declared.isBlob()) {
			return new OracleBlob(declared);
		}
		if (declared.isJson()) {
			return new OracleJson(declared);
		}
		return new OracleOther(declared);
	}

}
