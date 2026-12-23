package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Struct;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Map;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import oracle.sql.TIMESTAMP;
import oracle.sql.TIMESTAMPLTZ;
import oracle.sql.TIMESTAMPTZ;

/**
 * Converts scalar values between Java and JDBC, in both directions.
 *
 * <p>Each type has its own {@link BuiltInConverter}. What comes before them lives here: choosing
 * which one to use, handling {@code null} and unwrapping the driver's types, which need the
 * connection.
 *
 * <p>Here null is null in both directions, always.
 *
 * <p>It is public only for the rest of the library: this package is not part of the API and may
 * change.
 */
public final class ScalarCodec {

	/** Enum and boolean are not here: they depend on the enum class and on the literals of each point. */
	private static final Map<Class<?>, BuiltInConverter<?>> BY_TYPE = byType();

	private ScalarCodec() {
	}

	private static Map<Class<?>, BuiltInConverter<?>> byType() {
		BuiltInConverter<Integer> integers = new IntegerConverter();
		BuiltInConverter<Long> longs = new LongConverter();
		BuiltInConverter<Double> doubles = new DoubleConverter();
		BuiltInConverter<Float> floats = new FloatConverter();
		BuiltInConverter<Short> shorts = new ShortConverter();
		BuiltInConverter<Byte> bytes = new ByteConverter();
		BuiltInConverter<Character> chars = new CharacterConverter();
		return Map.ofEntries(
				Map.entry(LocalDate.class, new LocalDateConverter()),
				Map.entry(LocalDateTime.class, new LocalDateTimeConverter()),
				Map.entry(OffsetDateTime.class, new OffsetDateTimeConverter()),
				Map.entry(ZonedDateTime.class, new ZonedDateTimeConverter()),
				Map.entry(Instant.class, new InstantConverter()),
				Map.entry(BigDecimal.class, new BigDecimalConverter()),
				Map.entry(Integer.class, integers),
				Map.entry(int.class, integers),
				Map.entry(Long.class, longs),
				Map.entry(long.class, longs),
				Map.entry(Double.class, doubles),
				Map.entry(double.class, doubles),
				Map.entry(Float.class, floats),
				Map.entry(float.class, floats),
				Map.entry(String.class, new StringConverter()),
				Map.entry(Short.class, shorts),
				Map.entry(short.class, shorts),
				Map.entry(Byte.class, bytes),
				Map.entry(byte.class, bytes),
				Map.entry(Character.class, chars),
				Map.entry(char.class, chars),
				Map.entry(java.math.BigInteger.class, new BigIntegerConverter()),
				Map.entry(java.util.UUID.class, new UuidConverter()),
				Map.entry(java.util.Date.class, new UtilDateConverter()),
				Map.entry(java.sql.Date.class, new SqlDateConverter()),
				Map.entry(java.sql.Timestamp.class, new TimestampConverter()),
				Map.entry(byte[].class, new ByteArrayConverter()),
				Map.entry(java.sql.Clob.class, new ClobConverter()),
				Map.entry(java.sql.Blob.class, new BlobConverter()),
				Map.entry(java.time.Duration.class, new DurationConverter()),
				Map.entry(java.time.Period.class, new PeriodConverter()),
				Map.entry(io.github.rponte.penitent.json.PlsqlJson.class, new PlsqlJsonConverter()));
	}

	/**
	 * Whether the codec converts this Java type on its own, as a single value: the types of its table,
	 * enums and booleans. A cursor of such a type is read from its only column.
	 */
	public static boolean isScalar(Class<?> type) {
		return type.isPrimitive() || type.isEnum() || type == Boolean.class || BY_TYPE.containsKey(type);
	}

	/**
	 * Whether a value declared as {@code type} can cross to and from a scalar Oracle type (#206): a type Penitent
	 * converts, {@code java.sql.Date}, which the driver gives a {@code DATE} as, or a type one of them is a subtype of, as
	 * {@code CharSequence}, {@code Number} or {@code Object}, whose value is then checked by {@link #isCarriedValue}.
	 */
	public static boolean isCarried(Class<?> type) {
		if (isScalar(type) || type == java.sql.Date.class || type.isAssignableFrom(Boolean.class)) {
			return true;
		}
		for (Class<?> carried : BY_TYPE.keySet()) {
			if (!carried.isPrimitive() && type.isAssignableFrom(carried)) {
				return true;
			}
		}
		return false;
	}

	/** Whether a value of {@code type}, as sent, is one Penitent converts: a {@code java.sql.Date} as a {@code Date}. */
	public static boolean isCarriedValue(Class<?> type) {
		if (Enum.class.isAssignableFrom(type) || type == Boolean.class) {
			return true;
		}
		for (Class<?> carried : BY_TYPE.keySet()) {
			if (!carried.isPrimitive() && carried.isAssignableFrom(type)) {
				return true;
			}
		}
		return false;
	}

	/** Java → JDBC. {@code conversion} describes what the attribute/parameter expects. */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	public static Object encode(Object value, ValueConversion conversion) {
		if (value == null) {
			return null;
		}
		if (value instanceof Enum<?> e) {
			return new EnumConverter(e.getDeclaringClass()).toDatabase(e);
		}
		if (value instanceof Boolean b) {
			return new BooleanConverter(conversion).toDatabase(b);
		}
		BuiltInConverter converter = BY_TYPE.get(value.getClass());
		Object encoded = converter == null ? value : converter.toDatabase(value);
		// every scalar on its way in passes here, after the user's converter: a parameter, an attribute, an element
		// and a block's bind. A date beyond Oracle's range would be stored invalid, or as another date (#142)
		OracleDatetimeLimits.requireWithinIfDate(encoded);
		return encoded;
	}

	/**
	 * A value that did not fit in the type Java declared. It only lives until whoever knows the
	 * context (the attribute, the column, the routine) adds it to the message.
	 */
	public static final class ConversionException extends PlsqlMappingException {

		private static final long serialVersionUID = 1L;

		public ConversionException(String message) {
			super(message);
		}

		public ConversionException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	/**
	 * Why a Java type does not fit an Oracle date type, or {@code null} if it does. It only rejects
	 * what would lose or invent the time zone without any error, and then it applies in both
	 * directions.
	 *
	 * @param oracleType as the dictionary spells it: {@code ALL_TYPE_ATTRS} includes the precision,
	 *        as in {@code TIMESTAMP(6) WITH TIME ZONE}
	 */
	public static String temporalRefusal(String oracleType, Class<?> javaType) {
		if (oracleType.startsWith("TIMESTAMP") && oracleType.contains(" WITH ")) {
			// java.util.Date, java.sql.Date and java.sql.Timestamp go to the driver without a time zone too
			return javaType == LocalDateTime.class || javaType == LocalDate.class
					|| java.util.Date.class.isAssignableFrom(javaType)
					? javaType.getSimpleName() + " has no time zone; declare OffsetDateTime, ZonedDateTime or Instant"
					: null;
		}
		if (oracleType.equals("DATE") || oracleType.startsWith("TIMESTAMP")) {
			if (javaType == Instant.class) {
				return "Instant would need a time zone that " + oracleType + " does not store; declare LocalDateTime";
			}
			return javaType == OffsetDateTime.class || javaType == ZonedDateTime.class
					? javaType.getSimpleName() + " would lose the time zone, which " + oracleType
							+ " does not store; declare LocalDateTime"
					: null;
		}
		return null;
	}

	/** JDBC → Java, guided by the type Java declared. */
	public static Object decode(Object value, Class<?> targetType, ValueConversion conversion, Connection connection) {
		try {
			if (targetType == String.class && value instanceof TIMESTAMPLTZ) {
				// an instant, written in UTC: in the session's zone, which is the JVM's, it would differ by machine (#199)
				return TextConversions.isoText(unwrapOracleTimestamp(value, connection), true);
			}
			return convert(unwrapOracleTimestamp(lobText(value, targetType), connection), targetType, conversion);
		} catch (IllegalArgumentException | ArithmeticException e) {
			throw new ConversionException("cannot convert '" + value + "' to " + targetType.getName()
					+ ": " + e.getMessage(), e);
		}
	}

	/**
	 * A {@code CLOB} or an {@code NCLOB} read into a Java type other than a {@code Clob}: its text, as a {@code VARCHAR2}
	 * gives it, for a number, a {@code Character}, an enum, a {@code UUID} or a {@code Boolean} to read from it. The
	 * driver's {@code Clob} went to their converters as an object, and the read failed after the routine had run (#523).
	 */
	private static Object lobText(Object value, Class<?> targetType) {
		if (!(value instanceof java.sql.Clob clob) || java.sql.Clob.class.isAssignableFrom(targetType)
				|| targetType == Object.class) {
			return value;
		}
		try {
			return clob.getSubString(1, Math.toIntExact(clob.length()));
		} catch (SQLException e) {
			throw new ConversionException("failed to read a CLOB: " + e.getMessage(), e);
		}
	}

	/**
	 * A parameter or a function's return value. A {@code LocalDateTime} or {@code LocalDate} is asked
	 * of the driver as such, because its default, a {@code Timestamp}, goes through the JVM's time
	 * zone and moves a local time that zone skips.
	 *
	 * @param declared the Java type the value becomes, or the converter's database type
	 */
	public static Object read(CallableStatement statement, int position, Class<?> declared) throws SQLException {
		// a java.sql.Date by its date, from the local date and time the driver reads without the JVM's zone (#204)
		Object value = isLocalTemporal(declared) ? statement.getObject(position, declared)
				: declared == java.sql.Date.class ? statement.getObject(position, LocalDateTime.class)
						: statement.getObject(position);
		if (declared == String.class && (value instanceof java.sql.Date || value instanceof java.sql.Timestamp)) {
			// read as what it is, to be written whole (#199): a java.sql.Date's text leaves out a DATE's time, and
			// both go through the JVM's time zone, moving a time it skips, and lose a year before Christ
			value = statement.getObject(position, LocalDateTime.class);
		}
		// Driver 21 returns false for a null BOOLEAN, and only wasNull() tells them apart.
		return value instanceof Boolean && statement.wasNull() ? null : value;
	}

	/** {@code OracleTypes.JSON}, the type of a JSON column in a cursor, as drivers 21 and later give it. */
	private static final int JSON_COLUMN = 2016;

	public static boolean isJsonColumn(ResultSet rs, int column) throws SQLException {
		return rs.getMetaData().getColumnType(column) == JSON_COLUMN;
	}

	/**
	 * A cursor column, for the reason in {@link #read(CallableStatement, int, Class)}. Only a
	 * {@code DATE} or {@code TIMESTAMP} column: asked for a {@code LocalDateTime}, the driver would also
	 * drop the time zone of a column that has one, which has to be refused instead. A parameter needs
	 * no such check, because the dictionary already refused it before the call.
	 */
	public static Object read(ResultSet rs, int column, Class<?> declared) throws SQLException {
		// a JSON column, from 21c on, from its text: getObject fails with ORA-18722 on driver 23, and with
		// "getOracleObject not implemented" on driver 21, unless the connection sets oracle.jdbc.jsonDefaultGetObjectType
		if (isJsonColumn(rs, column)) {
			return JsonCodec.read(rs.getString(column), declared);
		}
		// a String too, for a date written into it (#199), as in read(CallableStatement, int, Class)
		// a java.sql.Date as well (#204)
		if (isLocalTemporal(declared) || declared == String.class || declared == java.sql.Date.class) {
			int type = rs.getMetaData().getColumnType(column);
			if (type == java.sql.Types.DATE || type == java.sql.Types.TIMESTAMP) {
				Class<?> asked = isLocalTemporal(declared) ? declared : LocalDateTime.class;
				return rs.getObject(column, asked);
			}
		}
		return rs.getObject(column);
	}

	/**
	 * What goes to the driver for an encoded value. A {@code LocalDateTime} or {@code LocalDate} goes as
	 * the driver's own {@code TIMESTAMP} or {@code DATE}, built from the local date and time: as a
	 * {@code Timestamp} it would go through the JVM's time zone; as itself, {@code createStruct} refuses
	 * it, and a parameter loses its SQL type, so Oracle can no longer choose between overloads. The log
	 * keeps the encoded value, which reads better.
	 *
	 * <p>The library builds them with {@link OracleDatetimeCodec}, not with the driver's
	 * {@code TIMESTAMP.of} and {@code DATE.of}: before driver 23, those go through the JVM's time zone,
	 * and a time that the zone skips moves an hour without any error.
	 */
	public static Object forDriver(Object encoded) {
		if (encoded instanceof LocalDateTime local) {
			return OracleDatetimeCodec.encodeTimestamp(local);
		}
		if (encoded instanceof LocalDate date) {
			return OracleDatetimeCodec.encodeDate(date);
		}
		return encoded;
	}

	/**
	 * {@link #forDriver(Object)} as the parameter's type, {@code oracleType}: a local date and time to a {@code DATE} as a
	 * {@code DATE}, its fraction dropped as Oracle drops it, and a local date to a {@code TIMESTAMP} as a
	 * {@code TIMESTAMP} at midnight. An {@code IN OUT} is registered with its type, and the driver refused a value of
	 * the other one with {@code ORA-17012: Parameter type conflict} (#204); an {@code IN} is converted by Oracle the same.
	 */
	public static Object forDriver(Object encoded, String oracleType) {
		if ("DATE".equals(oracleType) && encoded instanceof LocalDateTime local) {
			return OracleDatetimeCodec.encodeDate(local);
		}
		if ("DATE".equals(oracleType) && encoded instanceof java.sql.Timestamp timestamp) {
			// a Timestamp, or a java.util.Date sent as one: the local time it stands for, as the driver would send it
			return OracleDatetimeCodec.encodeDate(timestamp.toLocalDateTime());
		}
		if (oracleType != null && oracleType.startsWith("TIMESTAMP") && !oracleType.contains(" WITH ")
				&& encoded instanceof LocalDate date) {
			return OracleDatetimeCodec.encodeTimestamp(date.atStartOfDay());
		}
		return forDriver(encoded);
	}

	/** {@link #forDriver(Object)} for the attributes of a {@code Struct} or the elements of an array. */
	public static Object[] forComposite(Object[] encoded) throws SQLException {
		Object[] values = encoded.clone();
		for (int i = 0; i < values.length; i++) {
			values[i] = forDriver(values[i]);
		}
		return values;
	}

	/** The types without a time zone that the driver can deliver without going through the JVM's. */
	public static boolean isLocalTemporal(Class<?> type) {
		return type == LocalDateTime.class || type == LocalDate.class;
	}

	/**
	 * In a cursor, an attribute or an element, the driver may return its own types. Every one of them is read
	 * from its bytes, so that the result is the same on every driver version. The two with a time zone become
	 * {@link ZonedDateTime}, the only one that does not lose the region, and {@link TIMESTAMPLTZ} needs the
	 * connection because it does not store a time zone: the database's and the session's decide it (see
	 * {@link OracleTimeZoneCodec}). {@code DATE} and {@code TIMESTAMP} become {@link LocalDateTime}, without the
	 * JVM's time zone (see {@link OracleDatetimeCodec}).
	 */
	private static Object unwrapOracleTimestamp(Object value, Connection connection) {
		try {
			// Both from the bytes, not with the driver's toZonedDateTime() and zonedDateTimeValue(Connection): driver
			// 19 does not have them, and its OffsetDateTime versions lose the region. See OracleTimeZoneCodec.
			if (value instanceof TIMESTAMPTZ t) {
				return OracleTimeZoneCodec.decodeTimestampTz(t.toBytes());
			}
			if (value instanceof TIMESTAMPLTZ t) {
				return OracleTimeZoneCodec.decodeTimestampLtz(t.toBytes(), OracleTimeZoneCodec.databaseZone(connection),
						OracleTimeZoneCodec.sessionZone(connection));
			}
			// From the bytes, not with toLocalDateTime(): before driver 23, that goes through the JVM's time
			// zone, and 02:30 on the day the clocks jump comes back as 03:30. See OracleDatetimeCodec.
			if (value instanceof TIMESTAMP t) {
				return OracleDatetimeCodec.decode(t.toBytes());
			}
			if (value instanceof oracle.sql.DATE d) {
				return OracleDatetimeCodec.decode(d.toBytes());
			}
			// From the bytes: getDuration() and getPeriod() only exist from driver 23 on. See OracleIntervalCodec.
			if (value instanceof oracle.sql.INTERVALDS interval) {
				return OracleIntervalCodec.duration(interval.toBytes());
			}
			if (value instanceof oracle.sql.INTERVALYM interval) {
				return OracleIntervalCodec.period(interval.toBytes());
			}
			return value;
		} catch (SQLException e) {
			throw new ConversionException("failed to read " + value.getClass().getName() + ": " + e.getMessage(), e);
		}
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Object convert(Object value, Class<?> targetType, ValueConversion conversion) {
		if (value == null) {
			// a flag whose NULL means false, or true, as declared with @PlsqlBoolean(nullAs = ...) (#197)
			if ((targetType == Boolean.class || targetType == boolean.class) && conversion != null
					&& conversion.nullAs() != PlsqlBoolean.NullAs.NULL) {
				return conversion.nullAs() == PlsqlBoolean.NullAs.TRUE;
			}
			// turning it into false or 0 would hide a "not provided", and NULL is common in legacy data
			if (targetType.isPrimitive()) {
				throw new ConversionException("NULL does not fit in " + targetType.getName() + "; declare "
						+ java.lang.invoke.MethodType.methodType(targetType).wrap().returnType().getSimpleName());
			}
			return null;
		}
		if (targetType.isEnum()) {
			return new EnumConverter((Class) targetType).fromDatabase(value);
		}
		if (targetType == Boolean.class || targetType == boolean.class) {
			return new BooleanConverter(conversion).fromDatabase(value);
		}
		if (targetType == String.class) {
			// a date or a time into a String: ISO 8601, one form whatever the path, its time kept (#199)
			String iso = TextConversions.isoText(value, false);
			if (iso != null) {
				return iso;
			}
		}
		BuiltInConverter<?> converter = BY_TYPE.get(targetType);
		if (converter != null) {
			return converter.fromDatabase(value);
		}
		if (targetType.isInstance(value)) {
			return value;
		}
		throw new ConversionException("cannot convert " + value.getClass().getName()
				+ " to " + targetType.getName() + " (value: " + value + ")");
	}

	static void requireNoTimeZone(Object value, Class<?> targetType) {
		if (value instanceof ZonedDateTime || value instanceof OffsetDateTime) {
			throw new ConversionException(targetType.getSimpleName()
					+ " has no time zone; declare OffsetDateTime, ZonedDateTime or Instant");
		}
	}

	/**
	 * What the conversion needs to know besides the type: a boolean's literals, and what a {@code NULL} reads as
	 * (#197). A literal {@code null} is the type's: {@code Y} or {@code N} for a text, {@code 1} or {@code 0} for a
	 * number, chosen where the type is known. {@code numeric} says the type is a number, whose literals are compared as
	 * numbers: {@code 1.0} is {@code 1}.
	 */
	public record ValueConversion(String trueValue, String falseValue, PlsqlBoolean.NullAs nullAs, boolean numeric) {

		public ValueConversion(String trueValue, String falseValue) {
			this(trueValue, falseValue, PlsqlBoolean.NullAs.NULL, false);
		}

		public ValueConversion(String trueValue, String falseValue, PlsqlBoolean.NullAs nullAs) {
			this(trueValue, falseValue, nullAs, false);
		}

		public static final ValueConversion DEFAULT = new ValueConversion(null, null);

		/**
		 * The conversion {@code strategy} stands for, while the points move to their {@link BooleanStrategy} (#457): a
		 * text's literals, a number's, as numbers, or a BOOLEAN's {@code 1} and {@code 0}, each with its nullAs. Goes
		 * with this class once every point resolves its strategy.
		 */
		public static ValueConversion of(BooleanStrategy strategy) {
			if (strategy instanceof BooleanStrategy.TextFlag text) {
				return new ValueConversion(text.trueValue(), text.falseValue(), text.nullAs(), false);
			}
			if (strategy instanceof BooleanStrategy.NumericFlag number) {
				return new ValueConversion(number.shownTrue(), number.shownFalse(), number.nullAs(), true);
			}
			return NATIVE_BOOLEAN.withNullAs(strategy.nullAs());
		}

		/** How a BOOLEAN attribute crosses a {@link Struct}: there are no literals to choose. */
		public static final ValueConversion NATIVE_BOOLEAN = new ValueConversion("1", "0");

		/** The default for a boolean stored as a number. */
		public static final ValueConversion NUMERIC_BOOLEAN = new ValueConversion("1", "0");

		public static ValueConversion from(PlsqlBoolean annotation) {
			return annotation == null ? DEFAULT
					: new ValueConversion(blankAsType(annotation.trueValue()), blankAsType(annotation.falseValue()),
							annotation.nullAs());
		}

		/**
		 * Why the literals of {@code annotation} do not fit a number, or {@code null}: one declared that is not a number,
		 * refused when the routine or the type is described, rather than when a value fails to convert (#197).
		 */
		public static String numericLiteralRefusal(PlsqlBoolean annotation) {
			if (annotation == null) {
				return null;
			}
			for (String literal : new String[] { annotation.trueValue(), annotation.falseValue() }) {
				if (!literal.isBlank()) {
					try {
						new java.math.BigDecimal(literal.strip());
					} catch (NumberFormatException e) {
						return "the literal '" + literal + "' of @PlsqlBoolean is not a number";
					}
				}
			}
			return null;
		}

		/**
		 * Why a literal of {@code annotation} has blanks it cannot have, or {@code null} (#554): around it, which a
		 * {@code CHAR} does not need, since Oracle pads it on writing and a value read is compared without its blanks;
		 * or blanks only, which {@code ""} would be taken for, keeping the type's own literals. Refused when the routine,
		 * the type or the block is described, as on every point, rather than failing on the call or never reading back.
		 */
		public static String blanksRefusal(PlsqlBoolean annotation) {
			if (annotation == null) {
				return null;
			}
			for (String literal : new String[] { annotation.trueValue(), annotation.falseValue() }) {
				if (literal.isEmpty()) {
					continue;
				}
				if (literal.isBlank()) {
					return "the literal '" + literal + "' of @PlsqlBoolean is blanks only: \"\" keeps the type's own"
							+ " literals, and a flag stored as blanks takes a converter, with @PlsqlConvert";
				}
				if (!literal.strip().equals(literal)) {
					return "the literal '" + literal + "' of @PlsqlBoolean has blanks around it: declare it without them,"
							+ " as '" + literal.strip() + "': Oracle pads a CHAR, and a value read is compared without its"
							+ " blanks";
				}
			}
			return null;
		}

		/**
		 * Whether {@code annotation} declares a literal, either: {@code nullAs} alone declares none, and a block's
		 * {@code Boolean} then stays PL/SQL's {@code BOOLEAN} (#553).
		 */
		public static boolean declaresLiterals(PlsqlBoolean annotation) {
			return annotation != null && (!annotation.trueValue().isBlank() || !annotation.falseValue().isBlank());
		}

		private static String blankAsType(String literal) {
			return literal.isBlank() ? null : literal;
		}

		/** The literals for a value of a numeric type: {@code 1} and {@code 0} where none is declared. */
		public ValueConversion forNumber() {
			return new ValueConversion(trueValue == null ? "1" : trueValue, falseValue == null ? "0" : falseValue, nullAs,
					true);
		}

		/** The literals for a value of a text type: {@code Y} and {@code N} where none is declared. */
		public ValueConversion forText() {
			return new ValueConversion(trueValue == null ? "Y" : trueValue, falseValue == null ? "N" : falseValue, nullAs,
					numeric);
		}

		/** The same literals, with {@code NULL} read as {@code nullAs} says. */
		public ValueConversion withNullAs(PlsqlBoolean.NullAs nullAs) {
			return new ValueConversion(trueValue, falseValue, nullAs, numeric);
		}

		/** The same literals, with what {@code NULL} reads as taken from {@code annotation}. */
		public ValueConversion withNullAsOf(PlsqlBoolean annotation) {
			return annotation == null ? this : new ValueConversion(trueValue, falseValue, annotation.nullAs(), numeric);
		}
	}
}
