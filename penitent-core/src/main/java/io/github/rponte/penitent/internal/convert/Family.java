package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;

import io.github.rponte.penitent.json.PlsqlJson;

/**
 * What the families of {@link OracleType} share: the table of #507, what each family takes of a Java type, and the
 * refusal of a type it does not take, the same text for every family. A family adds its own refusals, which come first,
 * as a text to a date, and its table, {@link #takes}.
 */
abstract class Family {

	/** The Java types a number takes, sent and read: a numeric text and a Boolean of numeric literals too. */
	static final List<Class<?>> NUMBER_TAKES = List.of(Integer.class, Long.class, Short.class, Byte.class,
			BigInteger.class, BigDecimal.class, Double.class, Float.class, String.class, Boolean.class);

	/** A text's: an integer is written as its digits, a Boolean as its literal, an enum by its name. */
	static final List<Class<?>> TEXT_TAKES = List.of(String.class, Character.class, Enum.class, java.util.UUID.class,
			PlsqlJson.class, Integer.class, Long.class, Short.class, Byte.class, BigInteger.class, BigDecimal.class,
			Double.class, Float.class, Boolean.class);

	static final List<Class<?>> LOCAL_TAKES = List.of(LocalDate.class, LocalDateTime.class, java.util.Date.class);

	static final List<Class<?>> ZONED_TAKES = List.of(OffsetDateTime.class, ZonedDateTime.class, Instant.class);

	private final OracleScalar declared;

	/**
	 * {@link OracleScalar#isSimple}, kept: asked for each value sent, it reads the type's name once per predicate, all
	 * of them for a type that is none, as {@code JSON} (#594).
	 */
	private final boolean simple;

	Family(OracleScalar declared) {
		this.declared = declared;
		this.simple = declared.isSimple();
	}

	public OracleScalar declared() {
		return declared;
	}

	/** {@link SqlTypes#of} for the type's name, computed when first asked, as a type Penitent refuses has none. */
	private int sqlType = UNREAD;

	private static final int UNREAD = Integer.MIN_VALUE + 1;

	public final int sqlType() {
		int known = sqlType;
		if (known == UNREAD) {
			known = SqlTypes.of(declared.type());
			sqlType = known;
		}
		return known;
	}

	/** By {@code getObject}, as the driver gives it: a family that the path tested by its name overrides it (#596). */
	public Object read(java.sql.CallableStatement statement, int position, Class<?> declared, boolean out)
			throws java.sql.SQLException {
		return ScalarCodec.readObject(statement, position, declared);
	}

	/**
	 * A cursor's column, of the code {@code code} the metadata gives, which the column's plan keeps (#598): by
	 * {@code getObject}, as the driver gives it, unless the family asks otherwise.
	 */
	public Object read(java.sql.ResultSet rs, int column, Class<?> declared, int code) throws java.sql.SQLException {
		return rs.getObject(column);
	}

	/** The codec's decode, by the Java type, which the driver's class guides, for every family alike, for now. */
	public final Object received(Object raw, Class<?> javaType, BooleanStrategy flag, java.sql.Connection connection) {
		return ScalarCodec.decode(raw, javaType, flag, connection);
	}

	/** As the parameter's type, which an {@code IN OUT} is registered with (#204): a family with a setter of its own overrides it. */
	public void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException {
		statement.setObject(position, ScalarCodec.forDriver(bindable, declared.type()));
	}

	public final Object bindable(Object given, BooleanStrategy flag, Where.Parameter where,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection)
			throws java.sql.SQLException {
		// sent first, as the path sent it before it checked it (#608)
		Object value = sent(given, where);
		if (value == null) {
			return null;
		}
		requireFiniteBound(value, where.name());
		Object encoded;
		if (value instanceof Boolean literal) {
			// a literal for a CLOB or an NCLOB in a temporary LOB, as a text: as a VARCHAR2, an IN OUT, registered as
			// the LOB, failed in the driver, ORA-17012 (#511)
			encoded = lob(flag.toDatabase(literal), connection);
		} else {
			requireWithinNumberBound(value, where.name());
			encoded = lob(encodedBound(value, where.name()), connection);
		}
		// what PL/SQL cannot hold, before the call (#215)
		requirePlsqlLimit(encoded, where, session, connection);
		// a character the database's character set has not, which Oracle would replace, silently (#460); a CLOB's text
		// is checked as it goes in the temporary LOB made of it
		DatabaseCharset.requireHeld(encoded instanceof java.sql.Clob && !(encoded instanceof java.sql.NClob)
				? ScalarCodec.encode(value, flag) : encoded, declared, where, session);
		return encoded;
	}

	/**
	 * A stub's scalar, which {@code penitent-test} writes as PL/SQL and never sends (#606): checked as
	 * {@link #bindable} checks a value, in its order and with its messages, {@code named} naming it, as
	 * "the value it returns" for a return value. Without the temporary LOB a call binds a text or bytes through; with
	 * PL/SQL's 32,767, which the routine could not return nor set, nor a call send (#605). A {@code Boolean} is
	 * {@code flag}'s literal.
	 */
	public final Object writable(Object given, BooleanStrategy flag, Where where, String named,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection) {
		// sent first, as the stub sent it before it checked it (#608)
		Object value = sent(given, where);
		if (value == null) {
			return null;
		}
		if (value instanceof Boolean literal) {
			return flag.toDatabase(literal);
		}
		requireFiniteBound(value, named);
		requireWithinNumberBound(value, named);
		Object encoded = encodedBound(value, named);
		requirePlsqlLimit(encoded, where, session, connection);
		return encoded;
	}

	/**
	 * {@code NaN} or an infinity, for a type that does not hold it, such as a {@code NUMBER}: refused here, where the
	 * parameter is known, rather than as the driver's {@code IllegalArgumentException} or {@code NumberFormatException}.
	 * A {@code BINARY_*} holds it.
	 */
	void requireFiniteBound(Object value, String named) {
		boolean finite = value instanceof Double doubleValue ? Double.isFinite(doubleValue)
				: !(value instanceof Float floatValue) || Float.isFinite(floatValue);
		if (!finite) {
			throw new Refusal.NotFiniteToType(declared.type(), value).exception(new Where.Named(named));
		}
	}

	/**
	 * A number beyond {@code NUMBER}'s range, for a type that holds no more than a {@code NUMBER}: refused here, where
	 * the parameter is known, rather than as each driver's own error while binding. A {@code BINARY_*} holds it.
	 */
	void requireWithinNumberBound(Object value, String named) {
		try {
			OracleNumberLimits.requireWithinIfNumber(value);
		} catch (ScalarCodec.ConversionException e) {
			throw framed(e, named);
		}
	}

	/** A scalar encoded, whose refusal, such as a date beyond Oracle's range, names the parameter as above. */
	private Object encodedBound(Object value, String named) {
		try {
			return ScalarCodec.encode(value, null);
		} catch (ScalarCodec.ConversionException e) {
			throw framed(e, named);
		}
	}

	private io.github.rponte.penitent.exception.PlsqlMappingException framed(ScalarCodec.ConversionException e,
			String named) {
		return new io.github.rponte.penitent.exception.PlsqlMappingException(named + " is " + declared.type()
				+ ": " + e.getMessage(), e);
	}

	/** A value as the driver takes it in a temporary LOB: as it is, but for a {@code CLOB}'s and a {@code BLOB}'s. */
	Object lob(Object encoded, java.sql.Connection connection) throws java.sql.SQLException {
		return encoded;
	}

	/**
	 * What PL/SQL cannot hold of a parameter or a stub's return value, 32,767 bytes: nothing, but for a text's and bytes'
	 * family (#215, #605).
	 */
	void requirePlsqlLimit(Object bound, Where where,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection) {
	}

	public final int sentAsLobSqlType(Object bound, io.github.rponte.penitent.internal.dialect.Session session) {
		return sentAsLob(bound, session) ? lobSqlType() : SqlTypes.NONE;
	}

	/** Whether the driver sends {@code bound} as a LOB: never, but for a text's or bytes' family. */
	boolean sentAsLob(Object bound, io.github.rponte.penitent.internal.dialect.Session session) {
		return false;
	}

	/** The LOB the driver sends it as: a {@code CLOB}, but for bytes. */
	int lobSqlType() {
		return java.sql.Types.CLOB;
	}

	/**
	 * Two types are the same family of the same description: a record that holds one, a plan's slot or a collection,
	 * stays equal to another that holds an equal one, whichever instance each resolved (#582).
	 */
	@Override
	public final boolean equals(Object other) {
		return other != null && other.getClass() == getClass() && declared.equals(((Family) other).declared);
	}

	@Override
	public final int hashCode() {
		return getClass().hashCode() * 31 + declared.hashCode();
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + "[" + declared.shown() + "]";
	}

	/** The Java types this family takes (#507), or {@code null} for one whose own refusals decide, as a {@code RAW}. */
	abstract List<Class<?>> takes();

	/** A refusal of this family's own when sent, which comes before the table's, or {@code null}. */
	String sentOwn(Class<?> javaType) {
		return null;
	}

	/** As {@link #sentOwn}, read. */
	String readOwn(Class<?> javaType) {
		return null;
	}

	/** As {@link #sentOwn}, both ways. */
	String bothWaysOwn(Class<?> javaType) {
		return null;
	}

	public String timeZoneRefusal(Class<?> javaType) {
		return null;
	}

	/**
	 * What every family refuses of a value sent, first: a class Penitent does not carry, held by a declaration of one
	 * it does (#206), and a Java type the family does not take (#507); then the family's own, {@link #sentValue}.
	 */
	final Object sent(Object value, Where where) {
		if (value == null) {
			return null;
		}
		if (simple && !ScalarCodec.isCarriedValue(value.getClass())) {
			throw new Refusal.NotCarried(declared, value.getClass()).exception(where);
		}
		String refusal = refusal(value.getClass(), Direction.SENT);
		if (refusal != null) {
			throw new Refusal.OfType(refusal).exception(where);
		}
		return sentValue(value, where);
	}

	/**
	 * The checks of a value as encoded, in the order every path made them: the number's, then the declared length,
	 * then the character set.
	 */
	final Object encoded(Object value, Where where, io.github.rponte.penitent.internal.dialect.Session session) {
		return encoded(value, where, -1, session);
	}


	private Object encoded(Object value, Where where, int index,
			io.github.rponte.penitent.internal.dialect.Session session) {
		Object held = encodedValue(value);
		DeclaredLength.requireWithin(held, declared, where, index, session);
		DatabaseCharset.requireHeld(held, declared, where, index, session);
		return held;
	}

	/**
	 * A number, as encoded, within what a {@code NUMBER} holds: refused as a value alone, for the path to frame. A
	 * family that holds numbers of its own, as {@code BINARY_DOUBLE}, checks its own.
	 */
	Object encodedValue(Object value) {
		OracleNumberLimits.requireWithinIfNumber(value);
		return value;
	}

	/**
	 * Sent, encoded, checked as encoded, then {@link #forStruct}: the steps an attribute's value took in
	 * {@code TypeBinding}, in the same order (#584).
	 */
	public final Object toStructOrArray(Object value, Where where, BooleanStrategy flag,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection)
			throws java.sql.SQLException {
		return forStruct(encoded(ScalarCodec.encode(sent(value, where), flag), where, session), connection);
	}

	/**
	 * Sent, encoded by the path's {@code encoding}, checked as encoded, then {@link #forStruct}: the steps an element
	 * took in each path, in the same order (#586, #608).
	 */
	public final Object toStructOrArray(Object value, Where.Elements elements, int index,
			java.util.function.UnaryOperator<Object> encoding, io.github.rponte.penitent.internal.dialect.Session session,
			java.sql.Connection connection) throws java.sql.SQLException {
		return forStruct(encoded(encoding.apply(sent(value, elements)), elements, index, session), connection);
	}

	/**
	 * A value checked as encoded, as the driver takes it into a {@code Struct} or an {@code Array}: as it is, unless
	 * the family's needs more.
	 */
	Object forStruct(Object held, java.sql.Connection connection) throws java.sql.SQLException {
		return held;
	}

	/** A value this family takes, as it is sent: as it is, unless the family converts or refuses it. */
	Object sentValue(Object value, Where where) {
		return value;
	}

	public String refusal(Class<?> javaType, Direction direction) {
		if (javaType == null) {
			return null;
		}
		switch (direction) {
			case SENT -> {
				String own = sentOwn(javaType);
				return own != null ? own : familyRefusal(javaType, false);
			}
			case READ -> {
				String own = readOwn(javaType);
				return own != null ? own : familyRefusal(javaType, true);
			}
			default -> {
				String own = bothWaysOwn(javaType);
				if (own != null) {
					return own;
				}
				// an attribute's binding serves both ways, and a value sent is checked again as it is (#507): a String
				// reads a DATE attribute, and is refused when it would write one
				String sent = familyRefusal(javaType, false);
				return sent == null || familyRefusal(javaType, true) == null ? null : sent;
			}
		}
	}

	/**
	 * Why this type does not take {@code javaType}, or {@code null} (#507): each Oracle type takes the Java types of its
	 * family, and, read, a {@code String} too, the text of any value but bytes and a {@code BOOLEAN} (#199). Before, a
	 * pair no refusal named went to the driver: a {@code Period} reached an {@code INTERVAL DAY TO SECOND} attribute as
	 * another value on each call, a {@code byte[]} a {@code VARCHAR2} element as its {@code toString()}, an
	 * {@code Integer} 42 a {@code BOOLEAN} {@code IN OUT} as {@code FALSE} on 12.2; the others failed with the driver's
	 * or Oracle's error, naming neither type. A declared supertype, as {@code Number} or {@code CharSequence}, is taken
	 * where one of its subtypes is, and its value checked when sent; {@code Object} has its own refusal (#441).
	 *
	 * @param read whether the value is only read: an {@code OUT}, a return value, a cursor's column
	 */
	private String familyRefusal(Class<?> javaType, boolean read) {
		OracleScalar oracle = declared;
		List<Class<?>> takes = takes();
		if (takes == null || javaType == Object.class) {
			return null;
		}
		Class<?> type = boxed(javaType);
		// a BOOLEAN's text was "true" as a parameter and "1" as an attribute or an element: not one form (#507)
		if (read && type == String.class && !oracle.isBlob() && !oracle.isBoolean()) {
			return null;
		}
		// read, a supertype holds what the database gives: a CharSequence a text's String, a Number a number's
		boolean narrowed = read && ((type == CharSequence.class && !oracle.isText())
				|| (type == Number.class && !oracle.isNumber()));
		for (Class<?> taken : takes) {
			if (taken.isAssignableFrom(type) || (type.isAssignableFrom(taken) && !narrowed)) {
				return null;
			}
		}
		if (oracle.type() != null && timeZoneRefusal(type) != null) {
			// a date or a time with a time zone, or without one, has a refusal of its own, which every path checks
			return null;
		}
		String kind = oracle.isNumber() ? "a number" : oracle.isText() ? "a text" : oracle.isRowid() ? "a ROWID's text"
				: oracle.isDateTime() ? "a date and a time" : oracle.isBlob() ? "bytes" : "a " + oracle.javaTypeFor();
		return oracle.withArticle() + ", which takes " + kind + ", and " + articled(javaType) + " is not one: declare "
				+ OracleScalar.either(oracle.javaTypesToDeclare())
				+ (oracle.isText() ? ", formatting the value in Java as the routine expects it," : ",")
				+ " or a converter with @PlsqlConvert whose database type is one of them";
	}

	static Class<?> boxed(Class<?> type) {
		if (!type.isPrimitive()) {
			return type;
		}
		return type == int.class ? Integer.class : type == long.class ? Long.class : type == double.class
				? Double.class : type == float.class ? Float.class : type == boolean.class ? Boolean.class
						: type == char.class ? Character.class : type == short.class ? Short.class
								: type == byte.class ? Byte.class : type;
	}

	/** A {@code Character} or a {@code char}, a text of one character to the driver (#496). */
	static boolean isCharacter(Class<?> javaType) {
		return javaType == Character.class || javaType == char.class;
	}

	/** As a refusal names a text's Java type: {@code a String}, {@code a Character}, {@code a char}. */
	static String textName(Class<?> javaType) {
		return isCharacter(javaType) ? "a " + javaType.getSimpleName() : "a String";
	}

	static boolean isDateTime(Class<?> type) {
		return type == LocalDate.class || type == LocalDateTime.class || type == LocalTime.class
				|| type == OffsetDateTime.class || type == OffsetTime.class || type == ZonedDateTime.class
				|| type == Instant.class || java.util.Date.class.isAssignableFrom(type);
	}

	static String articled(Class<?> type) {
		return TextConversions.articledName(type.getSimpleName());
	}

	/** The type as a refusal of a time zone names it: as the dictionary spells it, in upper case. */
	String upperType() {
		return declared.type().toUpperCase(Locale.ROOT);
	}
}
