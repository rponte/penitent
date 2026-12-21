package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.Locale;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A value sent as another kind than the Oracle type it goes to, a text to a number, a number to a text, a date to a
 * text, a text to a date: converted in Java, the same whatever the session, where there is one conversion; refused,
 * saying how to state the format, where only the developer knows it (#199).
 *
 * <p>Oracle converted such a value itself, by the session's NLS settings, which the driver takes from the JVM's
 * locale and zone at logon: the same call answered differently by where the JVM ran, failing on one machine, writing
 * {@code 1,5} instead of {@code 1.5} on another, or rounding a decimal into an integer, silently. Penitent knows every
 * target's type from the dictionary, so it converts before the database does:
 *
 * <ul>
 * <li><b>a numeric text to a number</b>, read as {@link BigDecimal} reads it, a point as the decimal separator, an
 * optional sign and exponent, the blanks at its ends ignored, an empty text as {@code NULL}; anything else refused;</li>
 * <li><b>a decimal to an integer</b> refused, rather than rounded;</li>
 * <li><b>an integer to a text</b> written as its digits; <b>a decimal</b> refused, its separator the routine's to
 * know, which may read it back by its own session;</li>
 * <li><b>a text to an {@code INTERVAL}</b> read as Oracle reads its literal and ISO 8601, and refused where Oracle
 * would refuse it, or lose a part of it, silently: see {@link IntervalText};</li>
 * <li><b>a date or a time to a text</b>, <b>a text to a date or a time</b>, <b>a text to a {@code RAW}</b> and
 * <b>a text to a {@code BOOLEAN}</b> refused: the format, the encoding or the literals are the developer's to
 * state.</li>
 * </ul>
 *
 * <p>Reading, the other way, a date or a time read into a {@code String} is written in ISO 8601 by
 * {@link #isoText}, one form whatever its path, its time kept, and an instant of a {@code TIMESTAMP WITH LOCAL TIME
 * ZONE} in UTC rather than in the session's zone.
 */
public final class TextConversions {

	private TextConversions() {
	}

	/**
	 * Why sending a {@code javaType} to {@code target} is refused whatever the value, or {@code null}: what
	 * {@code validate} and a method's first call check, before any value.
	 */
	public static String sentRefusal(OracleScalar target, Class<?> javaType) {
		if (javaType == null) {
			return null;
		}
		if (target.isText() && isDateTime(javaType)) {
			return dateToText(target, articled(javaType));
		}
		// a Character too, which the driver sent as a text of one character: 'b' arrived as the byte 0x0B (#496)
		if (target.isRaw() && isCharacter(javaType)) {
			return textToRaw(target, javaType);
		}
		if (CharSequence.class.isAssignableFrom(javaType)) {
			if (target.isDateTime()) {
				return textToDate(target);
			}
			if (target.isRaw()) {
				return textToRaw(target, javaType);
			}
			if (target.isBoolean()) {
				return textToBoolean(target);
			}
		}
		// any other type but byte[] (#503): an enum or a Boolean went as its text, which Oracle read as hexadecimal
		if (target.isRaw() && isNotBytes(javaType)) {
			return notBytes(target, javaType, true);
		}
		return familyRefusal(target, javaType, false);
	}

	/**
	 * Why reading {@code source}, an Oracle text, into {@code javaType}, a date or a time, is refused, or {@code null}
	 * (#199): the text's format is the developer's to know. The driver read some forms only, a return value or an
	 * {@code OUT} into a {@code LocalDate} or a {@code LocalDateTime}, dropping a time or an offset without a word,
	 * and the session another text by its NLS settings, in a block.
	 */
	public static String readRefusal(OracleScalar source, Class<?> javaType) {
		if (isRawAsText(source, javaType)) {
			return source.withArticle() + ", and " + textName(javaType) + " would be read from it as hexadecimal, \"1A\""
					+ " for one byte: declare a byte[], and read it as new String(bytes, StandardCharsets.UTF_8), or"
					+ " HexFormat.of().formatHex(bytes) for hexadecimal";
		}
		if (source.isRaw() && isNotBytes(javaType)) {
			return notBytes(source, javaType, false);
		}
		String textDate = textDateRefusal(source, javaType, "would be read from its text");
		return textDate != null ? textDate : familyRefusal(source, javaType, true);
	}

	/**
	 * {@link #readRefusal} for a value that goes both ways, an attribute or a field, whose binding writes it and reads
	 * it.
	 */
	public static String bothWaysRefusal(OracleScalar source, Class<?> javaType) {
		if (isRawAsText(source, javaType)) {
			return source.withArticle() + ", and " + textName(javaType) + " would be written as hexadecimal and read"
					+ " from it as hexadecimal, \"1A\" for one byte: declare a byte[], as"
					+ " text.getBytes(StandardCharsets.UTF_8) and new String(bytes, StandardCharsets.UTF_8), or HexFormat"
					+ " for hexadecimal";
		}
		if (source.isRaw() && isNotBytes(javaType)) {
			return notBytes(source, javaType, true);
		}
		String textDate = textDateRefusal(source, javaType, "would be written into its text and read from it");
		if (textDate != null) {
			return textDate;
		}
		// an attribute's binding serves both ways, and a value sent is checked again as it is (#507): a String reads a
		// DATE attribute, and is refused when it would write one
		String sent = familyRefusal(source, javaType, false);
		return sent == null || familyRefusal(source, javaType, true) == null ? null : sent;
	}

	/** The Java types a number takes, sent and read: a numeric text and a Boolean of numeric literals too. */
	private static final List<Class<?>> NUMBER_TAKES = List.of(Integer.class, Long.class, Short.class, Byte.class,
			BigInteger.class, BigDecimal.class, Double.class, Float.class, String.class, Boolean.class);

	/** A text's: an integer is written as its digits, a Boolean as its literal, an enum by its name. */
	private static final List<Class<?>> TEXT_TAKES = List.of(String.class, Character.class, Enum.class,
			java.util.UUID.class, PlsqlJson.class, Integer.class, Long.class, Short.class, Byte.class, BigInteger.class,
			BigDecimal.class, Double.class, Float.class, Boolean.class);

	private static final List<Class<?>> LOCAL_TAKES = List.of(LocalDate.class, LocalDateTime.class,
			java.util.Date.class);

	private static final List<Class<?>> ZONED_TAKES = List.of(OffsetDateTime.class, ZonedDateTime.class,
			Instant.class);

	/**
	 * The Java types {@code oracle} takes, by its family (#507), or {@code null} for a type this does not check: an
	 * OBJECT, a collection, a {@code JSON}, a {@code RAW}, which {@link #notBytes} checks.
	 */
	private static List<Class<?>> takes(OracleScalar oracle) {
		if (oracle.isNumber()) {
			return NUMBER_TAKES;
		}
		if (oracle.isClob()) {
			List<Class<?>> clob = new java.util.ArrayList<>(TEXT_TAKES);
			clob.add(java.sql.Clob.class);
			return clob;
		}
		if (oracle.isText()) {
			return TEXT_TAKES;
		}
		if (oracle.isRowid()) {
			return List.of(String.class);
		}
		if (oracle.isDateTime()) {
			return oracle.type().toUpperCase(Locale.ROOT).contains(" WITH ") ? ZONED_TAKES : LOCAL_TAKES;
		}
		if (oracle.isDayToSecond()) {
			return List.of(java.time.Duration.class, String.class);
		}
		if (oracle.isYearToMonth()) {
			return List.of(java.time.Period.class, String.class);
		}
		if (oracle.isBlob()) {
			return List.of(byte[].class, java.sql.Blob.class);
		}
		if (oracle.isBoolean()) {
			return List.of(Boolean.class);
		}
		return null;
	}

	/**
	 * Why {@code oracle} does not take {@code javaType}, or {@code null} (#507): each Oracle type takes the Java types
	 * of its family, and, read, a {@code String} too, the text of any value but bytes and a {@code BOOLEAN} (#199). Before, a pair no refusal
	 * named went to the driver: a {@code Period} reached an {@code INTERVAL DAY TO SECOND} attribute as another value on
	 * each call, a {@code byte[]} a {@code VARCHAR2} element as its {@code toString()}, an {@code Integer} 42 a
	 * {@code BOOLEAN} {@code IN OUT} as {@code FALSE} on 12.2; the others failed with the driver's or Oracle's error,
	 * naming neither type. A declared supertype, as {@code Number} or {@code CharSequence}, is taken where one of its
	 * subtypes is, and its value checked when sent; {@code Object} has its own refusal (#441).
	 *
	 * @param read whether the value is only read: an {@code OUT}, a return value, a cursor's column
	 */
	private static String familyRefusal(OracleScalar oracle, Class<?> javaType, boolean read) {
		List<Class<?>> takes = takes(oracle);
		if (takes == null || javaType == null || javaType == Object.class) {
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
		if (oracle.type() != null && ScalarCodec.temporalRefusal(oracle.type().toUpperCase(Locale.ROOT), type) != null) {
			// a date or a time with a time zone, or without one, has a refusal of its own, which every path checks
			return null;
		}
		String kind = oracle.isNumber() ? "a number" : oracle.isText() ? "a text" : oracle.isRowid() ? "a ROWID's text"
				: oracle.isDateTime() ? "a date and a time" : oracle.isBlob() ? "bytes"
						: "a " + oracle.javaTypeFor();
		return oracle.withArticle() + ", which takes " + kind + ", and " + articled(javaType) + " is not one: declare "
				+ OracleScalar.either(oracle.javaTypesToDeclare())
				+ (oracle.isText() ? ", formatting the value in Java as the routine expects it," : ",")
				+ " or a converter with @PlsqlConvert whose database type is one of them";
	}

	private static Class<?> boxed(Class<?> type) {
		if (!type.isPrimitive()) {
			return type;
		}
		return type == int.class ? Integer.class : type == long.class ? Long.class : type == double.class
				? Double.class : type == float.class ? Float.class : type == boolean.class ? Boolean.class
						: type == char.class ? Character.class : type == short.class ? Short.class
								: type == byte.class ? Byte.class : type;
	}

	/**
	 * A {@code RAW} or a {@code LONG RAW} takes only a {@code byte[]} (#503); {@code Object} has its own refusal (#441),
	 * and a converter is checked by its database type, the application's to convert to.
	 */
	private static boolean isNotBytes(Class<?> javaType) {
		return javaType != null && javaType != byte[].class && javaType != Object.class;
	}

	/**
	 * Why a {@code RAW} or a {@code LONG RAW} is refused for {@code javaType}: before, an enum and a {@code Boolean}
	 * went as their text, which Oracle read as hexadecimal, {@code CAFE} as the bytes {@code 0xCAFE}, without an
	 * error; a read failed after the routine had run; the others failed with the driver's or Oracle's error.
	 */
	private static String notBytes(OracleScalar raw, Class<?> javaType, boolean sent) {
		boolean asText = javaType.isEnum() || javaType == Boolean.class || javaType == boolean.class
				|| javaType == java.util.UUID.class;
		return raw.withArticle() + ", which Penitent carries only as a byte[], and " + articled(javaType)
				+ " is not one" + (sent && asText ? ": it would go as its text, which Oracle reads as hexadecimal,"
						+ " \"CAFE\" as the bytes 0xCAFE;" : ":")
				+ " declare a byte[], or a converter with @PlsqlConvert whose database type is byte[]";
	}

	/**
	 * A {@code RAW} or a {@code LONG RAW} read into a {@code String} (#124): Oracle gives the bytes as hexadecimal,
	 * where the developer may mean the text they hold; as when sending one, the library does not pick.
	 */
	private static boolean isRawAsText(OracleScalar source, Class<?> javaType) {
		return javaType != null && source.isRaw()
				&& (CharSequence.class.isAssignableFrom(javaType) || isCharacter(javaType));
	}

	/** A {@code Character} or a {@code char}, a text of one character to the driver (#496). */
	private static boolean isCharacter(Class<?> javaType) {
		return javaType == Character.class || javaType == char.class;
	}

	/** As a refusal names a text's Java type: {@code a String}, {@code a Character}, {@code a char}. */
	private static String textName(Class<?> javaType) {
		return isCharacter(javaType) ? "a " + javaType.getSimpleName() : "a String";
	}

	private static String textDateRefusal(OracleScalar source, Class<?> javaType, String how) {
		if (javaType == null || !source.isText() || !isDateTime(javaType)) {
			return null;
		}
		return source.withArticle() + ", and " + articled(javaType) + " " + how + " by a format the text does not"
				+ " state, which only you know: declare a String and parse it in Java with that format, as"
				+ " LocalDate.parse(text, DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter with"
				+ " @PlsqlConvert; or declare the value a DATE, if the routine is the application's";
	}

	/**
	 * Why {@code javaType}, declared for a value of {@code target}, is refused, or {@code null} (#206): a type Penitent
	 * does not carry, without a converter, which the driver refused with its own error, was refused after the routine
	 * ran, or written as its {@code toString()}.
	 *
	 * @param registered the Java types of the registry's converters, to say when one is of a supertype or a subtype
	 */
	public static String unknownRefusal(OracleScalar target, Class<?> javaType,
			java.util.Collection<Class<?>> registered) {
		if (javaType == null || !target.isSimple() || ScalarCodec.isCarried(javaType)) {
			return null;
		}
		String name = javaType.getSimpleName();
		StringBuilder why = new StringBuilder(target.withArticle()).append(", and ").append(name)
				.append(" is not a type Penitent carries: declare a converter, as PlsqlConverter<").append(name)
				.append(", ").append(target.javaTypeFor()).append(">, with @PlsqlConvert or in a registry");
		if (target.isText() && (java.util.Map.class.isAssignableFrom(javaType)
				|| java.util.List.class.isAssignableFrom(javaType))) {
			// a text does not say that it is JSON, and the library does not guess it (#136)
			why.append("; for a JSON document kept as text, declare PlsqlJson, which says that the text is JSON, and"
					+ " read it with map() or list()");
		}
		for (Class<?> converted : registered) {
			if (converted != javaType && (converted.isAssignableFrom(javaType) || javaType.isAssignableFrom(converted))) {
				why.append("; a converter applies to its exact type: the registry's for ")
						.append(converted.getSimpleName()).append(" does not apply to ").append(name);
			}
		}
		return why.toString();
	}

	/**
	 * {@code value}, as it is sent to {@code target}: converted in Java, or as it is; refused, naming {@code what},
	 * as {@code "P_VALUE of PKG.F"}, when no single conversion exists.
	 */
	public static Object toSend(Object value, OracleScalar target, String what) {
		if (value == null) {
			return null;
		}
		if (target.isSimple() && !ScalarCodec.isCarriedValue(value.getClass())) {
			// declared as a type Penitent carries a subtype of, as Object or CharSequence, holding another (#206)
			throw refused(what, target.withArticle() + ", and the value is " + articled(value.getClass())
					+ ", which is not a type Penitent carries: send " + articledName(target.javaTypeFor())
					+ ", or declare a converter with @PlsqlConvert or in a registry");
		}
		String refusal = sentRefusal(target, value.getClass());
		if (refusal != null) {
			throw refused(what, refusal);
		}
		if (target.isDayToSecond() && value instanceof CharSequence text) {
			return IntervalText.duration(text.toString(), target, what);
		}
		if (target.isYearToMonth() && value instanceof CharSequence text) {
			return IntervalText.period(text.toString(), target, what);
		}
		if (target.isDayToSecond() && value instanceof java.time.Duration duration) {
			return IntervalText.checked(duration, target, what);
		}
		if (target.isYearToMonth() && value instanceof java.time.Period period) {
			return IntervalText.checked(period, target, what);
		}
		if (target.isNumber() && value instanceof CharSequence text) {
			value = numberOf(text.toString(), target, what);
			if (value == null) {
				return null;
			}
		}
		if (target.isInteger() && hasFraction(value)) {
			throw refused(what, target.withArticle() + ", an integer, and " + plain(value) + " has a fraction, which"
					+ " Oracle would round, silently: send an integer, rounding it in Java as it is meant, as"
					+ " value.setScale(0, RoundingMode.HALF_UP)");
		}
		if (target.isText() && isNumber(value)) {
			if (hasFraction(value) || !isFinite(value)) {
				throw refused(what, target.withArticle() + ", and " + plain(value) + " has a fraction: its text would"
						+ " need a decimal separator, which Oracle would take from the session, by the JVM's locale, and"
						+ " which the routine may read back by its own. Format it in Java and send a String, as"
						+ " value.toPlainString() or with the separator the routine expects, or declare a converter with"
						+ " @PlsqlConvert");
			}
			return integral(value).toPlainString();
		}
		// a number a BINARY_DOUBLE or a BINARY_FLOAT does not hold exactly, refused, rather than approximated (#508)
		return BinaryFloatingPoint.sent(value, target, what);
	}

	private static PlsqlMappingException refused(String what, String why) {
		return new PlsqlMappingException(what + " is " + why);
	}

	/** A number's text, as {@link BigDecimal} reads it, the blanks at its ends ignored: {@code null} for an empty one. */
	private static BigDecimal numberOf(String text, OracleScalar target, String what) {
		String trimmed = text.strip();
		if (trimmed.isEmpty()) {
			// as Oracle takes an empty text, NULL
			return null;
		}
		try {
			return new BigDecimal(trimmed);
		} catch (NumberFormatException e) {
			String doubles = target.isBinaryFloatingPoint()
					? "; for a NaN or an infinity, send a Double, as Double.NaN" : "";
			throw refused(what, target.withArticle() + ", and '" + text + "' is not a number read the same way on every"
					+ " session: write it with a point as the decimal separator and no group separator, as 1.5, or send"
					+ " a BigDecimal" + doubles + ". Oracle would read it by the session's NLS settings, which come from"
					+ " the JVM's locale, so that 1,5 is a number on some machines and an error on others");
		}
	}

	private static String dateToText(OracleScalar target, String javaType) {
		return target.withArticle() + ", and " + javaType + " would be written in the session's date format, which comes"
				+ " from the JVM's locale, and which the routine may not expect: format it in Java and send a String, as"
				+ " value.format(DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter with @PlsqlConvert;"
				+ " or declare the parameter a DATE, if the routine is the application's";
	}

	private static String textToDate(OracleScalar target) {
		return target.withArticle() + ", and a String would be read in the session's date format, which comes from the"
				+ " JVM's locale: send a java.time value, as a LocalDate, a LocalDateTime or an OffsetDateTime, parsing"
				+ " the text in Java with the format it is written in, or declare a converter with @PlsqlConvert";
	}

	private static String textToRaw(OracleScalar target, Class<?> javaType) {
		return target.withArticle() + ", and Oracle would read " + textName(javaType) + " as hexadecimal, \"1A\" as one"
				+ " byte" + (isCharacter(javaType) ? ", and 'b' as the byte 0x0B" : "") + ": send a byte[], as"
				+ " text.getBytes(StandardCharsets.UTF_8), or HexFormat.of().parseHex(text) for hexadecimal";
	}

	private static String textToBoolean(OracleScalar target) {
		return target.withArticle() + ", and a String has no truth value Oracle reads: send a Boolean, or declare the"
				+ " literals the text stands for with @PlsqlBoolean";
	}

	private static boolean isNumber(Object value) {
		return value instanceof Number;
	}

	private static boolean isFinite(Object value) {
		return !(value instanceof Double d && !Double.isFinite(d)) && !(value instanceof Float f && !Float.isFinite(f));
	}

	/** Whether {@code value}, a number, is not a whole one: {@code 42.0} is one, {@code 1.5} is not. */
	private static boolean hasFraction(Object value) {
		if (value instanceof BigDecimal decimal) {
			return decimal.signum() != 0 && decimal.stripTrailingZeros().scale() > 0;
		}
		if (value instanceof Double || value instanceof Float) {
			double d = ((Number) value).doubleValue();
			return Double.isFinite(d) && d != Math.rint(d);
		}
		return false;
	}

	private static BigDecimal integral(Object value) {
		if (value instanceof BigDecimal decimal) {
			return decimal.signum() == 0 ? BigDecimal.ZERO : decimal.stripTrailingZeros();
		}
		if (value instanceof BigInteger integer) {
			return new BigDecimal(integer);
		}
		if (value instanceof Double || value instanceof Float) {
			return new BigDecimal(value.toString()).stripTrailingZeros();
		}
		return BigDecimal.valueOf(((Number) value).longValue());
	}

	private static String plain(Object value) {
		return value instanceof BigDecimal decimal ? decimal.toPlainString() : String.valueOf(value);
	}

	private static boolean isDateTime(Class<?> type) {
		return type == LocalDate.class || type == LocalDateTime.class || type == LocalTime.class
				|| type == OffsetDateTime.class || type == OffsetTime.class || type == ZonedDateTime.class
				|| type == Instant.class || java.util.Date.class.isAssignableFrom(type);
	}

	private static String articled(Class<?> type) {
		return articledName(type.getSimpleName());
	}

	static String articledName(String name) {
		return ("AEIOU".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
	}

	private static final DateTimeFormatter LOCAL = new DateTimeFormatterBuilder()
			.append(DateTimeFormatter.ISO_LOCAL_DATE).appendLiteral('T').appendPattern("HH:mm:ss")
			.appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).toFormatter(Locale.ROOT);

	private static final DateTimeFormatter OFFSET = new DateTimeFormatterBuilder().append(LOCAL)
			.appendOffset("+HH:MM", "Z").toFormatter(Locale.ROOT);

	/**
	 * A date or a time read from the database, written into a {@code String}: ISO 8601, the seconds always, the
	 * fraction when there is one, the offset of a value that has one, its region after it, as
	 * {@code 2026-11-28T13:45:00-03:00[America/Sao_Paulo]}; and a {@code TIMESTAMP WITH LOCAL TIME ZONE}, an instant,
	 * in UTC, as {@code 2026-11-28T16:45:00Z}, not in the session's zone, which is the JVM's. {@code null} for a value
	 * that is not a date or a time.
	 *
	 * @param localTimeZone whether it is a {@code TIMESTAMP WITH LOCAL TIME ZONE}, read in the session's zone
	 */
	public static String isoText(Object value, boolean localTimeZone) {
		if (value instanceof java.sql.Timestamp timestamp) {
			return LOCAL.format(timestamp.toLocalDateTime());
		}
		if (value instanceof java.sql.Date date) {
			return LOCAL.format(new java.sql.Timestamp(date.getTime()).toLocalDateTime());
		}
		if (value instanceof LocalDateTime dateTime) {
			return LOCAL.format(dateTime);
		}
		if (value instanceof LocalDate date) {
			return LOCAL.format(date.atStartOfDay());
		}
		if (value instanceof ZonedDateTime zoned) {
			if (localTimeZone) {
				return OFFSET.format(zoned.withZoneSameInstant(ZoneOffset.UTC).toOffsetDateTime());
			}
			String offset = OFFSET.format(zoned.toOffsetDateTime());
			return zoned.getZone() instanceof ZoneOffset ? offset : offset + "[" + zoned.getZone().getId() + "]";
		}
		if (value instanceof OffsetDateTime offset) {
			return OFFSET.format(localTimeZone ? offset.withOffsetSameInstant(ZoneOffset.UTC) : offset);
		}
		return null;
	}
}
