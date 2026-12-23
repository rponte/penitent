package io.github.rponte.penitent.internal.convert;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

/**
 * The refusals of the families' own, which the {@link OracleType}s share: a date to a text, a text to a date, a text
 * to a {@code RAW} or a {@code BOOLEAN}, bytes, and a time zone lost or invented, word for word as they were (#567).
 */
final class Texts {

	private Texts() {
	}

	static String dateToText(OracleScalar target, String javaType) {
		return target.withArticle() + ", and " + javaType + " would be written in the session's date format, which comes"
				+ " from the JVM's locale, and which the routine may not expect: format it in Java and send a String, as"
				+ " value.format(DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter with @PlsqlConvert;"
				+ " or declare the parameter a DATE, if the routine is the application's";
	}

	static String textToDate(OracleScalar target) {
		return target.withArticle() + ", and a String would be read in the session's date format, which comes from the"
				+ " JVM's locale: send a java.time value, as a LocalDate, a LocalDateTime or an OffsetDateTime, parsing"
				+ " the text in Java with the format it is written in, or declare a converter with @PlsqlConvert";
	}

	static String textToRaw(OracleScalar target, Class<?> javaType) {
		return target.withArticle() + ", and Oracle would read " + Family.textName(javaType) + " as hexadecimal, \"1A\""
				+ " as one byte" + (Family.isCharacter(javaType) ? ", and 'b' as the byte 0x0B" : "") + ": send a byte[],"
				+ " as text.getBytes(StandardCharsets.UTF_8), or HexFormat.of().parseHex(text) for hexadecimal";
	}

	static String textToBoolean(OracleScalar target) {
		return target.withArticle() + ", and a String has no truth value Oracle reads: send a Boolean, or declare the"
				+ " literals the text stands for with @PlsqlBoolean";
	}

	/** Why a text is refused for {@code javaType}, a date or a time, or {@code null} (#199). */
	static String textDateRefusal(OracleScalar source, Class<?> javaType, String how) {
		if (!Family.isDateTime(javaType)) {
			return null;
		}
		return source.withArticle() + ", and " + Family.articled(javaType) + " " + how + " by a format the text does not"
				+ " state, which only you know: declare a String and parse it in Java with that format, as"
				+ " LocalDate.parse(text, DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter with"
				+ " @PlsqlConvert; or declare the value a DATE, if the routine is the application's";
	}

	/**
	 * A {@code RAW} or a {@code LONG RAW} takes only a {@code byte[]} (#503); {@code Object} has its own refusal (#441),
	 * and a converter is checked by its database type, the application's to convert to.
	 */
	static boolean isNotBytes(Class<?> javaType) {
		return javaType != byte[].class && javaType != Object.class;
	}

	/**
	 * A {@code RAW} or a {@code LONG RAW} read into a {@code String} (#124): Oracle gives the bytes as hexadecimal, where
	 * the developer may mean the text they hold; as when sending one, the library does not pick.
	 */
	static boolean isRawAsText(Class<?> javaType) {
		return CharSequence.class.isAssignableFrom(javaType) || Family.isCharacter(javaType);
	}

	/**
	 * Why a {@code RAW} or a {@code LONG RAW} is refused for {@code javaType}: before, an enum and a {@code Boolean}
	 * went as their text, which Oracle read as hexadecimal, {@code CAFE} as the bytes {@code 0xCAFE}, without an
	 * error; a read failed after the routine had run; the others failed with the driver's or Oracle's error.
	 */
	static String notBytes(OracleScalar raw, Class<?> javaType, boolean sent) {
		boolean asText = javaType.isEnum() || javaType == Boolean.class || javaType == boolean.class
				|| javaType == java.util.UUID.class;
		return raw.withArticle() + ", which Penitent carries only as a byte[], and " + Family.articled(javaType)
				+ " is not one" + (sent && asText ? ": it would go as its text, which Oracle reads as hexadecimal,"
						+ " \"CAFE\" as the bytes 0xCAFE;" : ":")
				+ " declare a byte[], or a converter with @PlsqlConvert whose database type is byte[]";
	}

	/**
	 * A {@code DATE} or a {@code TIMESTAMP}, {@code oracleType} as the dictionary spells it, which stores no time zone:
	 * an {@code Instant} would need one, and an {@code OffsetDateTime} or a {@code ZonedDateTime} would lose it.
	 */
	static String localTimeZoneRefusal(String oracleType, Class<?> javaType) {
		if (javaType == Instant.class) {
			return "Instant would need a time zone that " + oracleType + " does not store; declare LocalDateTime";
		}
		return javaType == OffsetDateTime.class || javaType == ZonedDateTime.class
				? javaType.getSimpleName() + " would lose the time zone, which " + oracleType
						+ " does not store; declare LocalDateTime"
				: null;
	}

	/** A type with a time zone: {@code java.util.Date}, {@code java.sql.Date} and a {@code Timestamp} have none. */
	static String zonedTimeZoneRefusal(Class<?> javaType) {
		return javaType == LocalDateTime.class || javaType == LocalDate.class
				|| java.util.Date.class.isAssignableFrom(javaType)
				? javaType.getSimpleName() + " has no time zone; declare OffsetDateTime, ZonedDateTime or Instant"
				: null;
	}
}
