package io.github.rponte.penitent.internal.convert;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Period;
import java.util.Locale;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Why a value is refused, as a value: its kind and what it was refused for, its text built only when it is shown,
 * naming where the value is (decision 0002, #573). A test asserts the kind and the fields; the words are in one
 * place, here, pinned by {@code ValueRefusalsTextTest} and {@code ValueRefusalsByPathTextTest}.
 *
 * <p>A refusal is thrown as the exception it always was: one that names where the value is, {@link Named}, as a
 * {@link PlsqlMappingException}; one of the value alone, {@link Bare}, as a {@link ScalarCodec.ConversionException},
 * which the path frames with where the value is.
 */
public sealed interface Refusal {

	/** A refusal that names where the value is: its message starts with {@link Where#shown()}. */
	sealed interface Named extends Refusal {

		/** The whole message: where the value is, as {@link Where#shown()}, then why it is refused. */
		String message(Where where);

		/** As it is thrown. */
		default PlsqlMappingException exception(Where where) {
			return new PlsqlMappingException(message(where));
		}
	}

	/**
	 * A refusal of the value alone, which the path frames with where it is, as {@code attribute N of T: } or
	 * {@code element 2 of T: }: thrown as a {@link ScalarCodec.ConversionException}, which each path catches to frame.
	 */
	sealed interface Bare extends Refusal {

		/** Why the value is refused, with no place: the path adds it. */
		String message();

		/** As it is thrown, for the path to frame. */
		default ScalarCodec.ConversionException exception() {
			return new ScalarCodec.ConversionException(message());
		}

		/** As it is thrown, with the failure that showed it. */
		default ScalarCodec.ConversionException exception(Throwable cause) {
			return new ScalarCodec.ConversionException(message(), cause);
		}
	}

	/** A number beyond the magnitudes a {@code NUMBER} holds. */
	record BeyondNumberRange(Object value) implements Bare {

		@Override
		public String message() {
			return "the value " + value + " is beyond the range of Oracle's NUMBER, whose magnitude goes from 1E-130 to"
					+ " just under 1E+126, besides 0: send a value within it, or declare the Oracle type BINARY_DOUBLE,"
					+ " which holds up to about 1.8E+308";
		}
	}

	/** {@code NaN} or an infinity, to a {@code NUMBER}, as an attribute or an element (#570). */
	record NotFinite(Object value) implements Bare {

		@Override
		public String message() {
			return "a NUMBER holds no NaN nor infinity, and the value is " + value
					+ ": declare it BINARY_DOUBLE or BINARY_FLOAT, or send a finite value";
		}
	}

	/** A date beyond Oracle's, as its fields, or, for one with a zone, as its instant in UTC. */
	record BeyondDateRange(Object value, java.time.LocalDateTime utc) implements Bare {

		@Override
		public String message() {
			return "the value " + value + (utc == null ? "" : ", which is " + utc + " in UTC,")
					+ " is beyond the range of Oracle's dates, from January 1, 4712 BC (java.time's -4711-01-01) to"
					+ " December 31, 9999: Oracle would store it as an invalid date, or as another date";
		}
	}

	/**
	 * An encoded value a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} does not hold: a number, or a flag's literal
	 * of {@code @PlsqlBoolean} (#508, #555).
	 */
	record NotHeldEncoded(Object encoded, Number number, boolean single) implements Bare {

		@Override
		public String message() {
			return (encoded instanceof Number ? "" : "the literal ") + BinaryFloatingPoint.shown(number)
					+ " is not held by " + (single ? "a BINARY_FLOAT" : "a BINARY_DOUBLE") + ", which would get "
					+ BinaryFloatingPoint.arrival(number, single) + " instead: declare a literal it holds with"
					+ " @PlsqlBoolean";
		}
	}

	/** A value of a class Penitent does not carry, held by a declaration of one it does, as {@code Object} (#206). */
	record NotCarried(OracleScalar target, Class<?> valueType) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + target.withArticle() + ", and the value is "
					+ TextConversions.articled(valueType) + ", which is not a type Penitent carries: send "
					+ TextConversions.articledName(target.javaTypeFor())
					+ ", or declare a converter with @PlsqlConvert or in a registry";
		}
	}

	/** A Java type the Oracle type does not take, as its family refuses it (#507). */
	record OfType(String refusal) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + refusal;
		}
	}

	/** A text to a number that is not one read the same way on every session. */
	record NumberText(OracleScalar target, String text) implements Named {

		@Override
		public String message(Where where) {
			String doubles = target.isBinaryFloatingPoint()
					? "; for a NaN or an infinity, send a Double, as Double.NaN" : "";
			return where.shown() + " is " + target.withArticle() + ", and '" + text + "' is not a number read the same"
					+ " way on every session: write it with a point as the decimal separator and no group separator, as"
					+ " 1.5, or send a BigDecimal" + doubles + ". Oracle would read it by the session's NLS settings,"
					+ " which come from the JVM's locale, so that 1,5 is a number on some machines and an error on"
					+ " others";
		}
	}

	/** {@code NaN} or an infinity, to a parameter or a return value of a type that holds neither, as a {@code NUMBER}. */
	record NotFiniteToType(String dataType, Object value) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + dataType + ", which holds no NaN nor infinity, and the value is " + value
					+ ": declare the parameter BINARY_DOUBLE or BINARY_FLOAT, or send a finite value";
		}
	}

	/** A number with a fraction, to an integer, which Oracle would round. */
	record IntegerFraction(OracleScalar target, Object value) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + target.withArticle() + ", an integer, and " + TextConversions.plain(value)
					+ " has a fraction, which Oracle would round, silently: send an integer, rounding it in Java as it"
					+ " is meant, as value.setScale(0, RoundingMode.HALF_UP)";
		}
	}

	/** More digits after the point than a {@code NUMBER(p,s)} keeps, which Oracle would round (#659). */
	record NumberScale(OracleScalar target, Object value, int needed) implements Named {

		@Override
		public String message(Where where) {
			int scale = target.scale() == null ? 0 : target.scale();
			return where.shown() + " is " + numberDeclared(target) + ", and " + TextConversions.plain(value)
					+ " needs a scale of " + needed + ", beyond its " + scale + ": Oracle would round it, silently, where"
					+ " it is stored or assigned. Round it in Java as it is meant, as value.setScale(" + scale
					+ ", RoundingMode.HALF_UP)";
		}
	}

	/** More digits before the point than a {@code NUMBER(p,s)} holds, {@code p - s} (#659). */
	record NumberPrecision(OracleScalar target, Object value, int digits, int held) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + numberDeclared(target) + ", and " + TextConversions.plain(value) + " has "
					+ digits + " digits before the point, more than the " + held + " it holds: Oracle would refuse it"
					+ " where it is stored or assigned, with ORA-01438 or ORA-06502. Send a value it holds, or declare"
					+ " it larger";
		}
	}

	/** A {@code NUMBER} as declared: {@code a NUMBER(10,2)}, {@code a NUMBER(5)}, {@code a NUMBER(*,2)}. */
	private static String numberDeclared(OracleScalar target) {
		String precision = target.precision() == null ? "*" : target.precision().toString();
		Integer scale = target.scale();
		return "a NUMBER(" + precision + (scale == null || scale == 0 && target.precision() != null ? "" : "," + scale)
				+ ")";
	}

	/** {@code NaN} or an infinity, to a text, whose text would be Java's (#570). */
	record TextOfNonFinite(OracleScalar target, Object value) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + target.withArticle() + ", and " + TextConversions.plain(value)
					+ " is not a finite number: its text would be Java's, \"" + value + "\", which no routine reads as"
					+ " a number. Send a String, if that text is meant, or declare the parameter BINARY_DOUBLE or"
					+ " BINARY_FLOAT";
		}
	}

	/** A number with a fraction, to a text, which would need the session's decimal separator. */
	record TextOfFraction(OracleScalar target, Object value) implements Named {

		@Override
		public String message(Where where) {
			return where.shown() + " is " + target.withArticle() + ", and " + TextConversions.plain(value)
					+ " has a fraction: its text would need a decimal separator, which Oracle would take from the"
					+ " session, by the JVM's locale, and which the routine may read back by its own. Format it in Java"
					+ " and send a String, as value.toPlainString() or with the separator the routine expects, or"
					+ " declare a converter with @PlsqlConvert";
		}
	}

	/** A number a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} does not hold, and would approximate (#508). */
	record NotExactBinary(OracleScalar target, Number number) implements Named {

		@Override
		public String message(Where where) {
			boolean single = target.isBinaryFloat();
			return where.shown() + " is " + target.withArticle() + ", binary floating point, which does not hold "
					+ BinaryFloatingPoint.shown(number) + " and would get " + BinaryFloatingPoint.arrival(number, single)
					+ " instead, silently: send "
					+ (single ? "a Float, as value.floatValue()" : "a Double, as value.doubleValue()")
					+ ", if the approximation is meant, or declare it a NUMBER in PL/SQL, if it is the application's";
		}
	}

	/** An interval's text that is neither Oracle's literal nor ISO 8601. */
	record IntervalNotRead(OracleScalar target, String text) implements Named {

		@Override
		public String message(Where where) {
			return subject(where, target, text) + "is not an interval read the same way everywhere: write it as"
					+ " Oracle's literal, as " + (target.isDayToSecond()
							? "+01 02:03:04.5, or in ISO 8601, as P1DT2H3M4.5S, or send a Duration"
							: "01-02, or in ISO 8601, as P1Y2M, or send a Period");
		}
	}

	/** A field of Oracle's day-to-second literal beyond its range, as hours above 23. */
	record IntervalFieldRange(OracleScalar target, String text) implements Named {

		@Override
		public String message(Where where) {
			return subject(where, target, text) + "has a field beyond its range: Oracle's literal takes hours up to 23,"
					+ " minutes and seconds up to 59; write a longer one in ISO 8601, as PT26H";
		}
	}

	/** A month above 11 in Oracle's year-to-month literal. */
	record IntervalMonth(OracleScalar target, String text, BigInteger months) implements Named {

		@Override
		public String message(Where where) {
			return subject(where, target, text) + "has a month of " + months + ": Oracle's literal takes months up to"
					+ " 11; write 1-00 for a year, or P14M in ISO 8601";
		}
	}

	/** Days or a time, in an ISO 8601 text to a year-to-month interval, which would drop them. */
	record IntervalDaysOrTime(OracleScalar target, String text, boolean days, boolean time) implements Named {

		@Override
		public String message(Where where) {
			return subject(where, target, text) + "has " + (days && time ? "days and a time" : days ? "days" : "a time")
					+ ", which an INTERVAL YEAR TO MONTH does not hold, and Oracle would drop, silently: send years and"
					+ " months only, or a Duration to an INTERVAL DAY TO SECOND";
		}
	}

	/**
	 * More digits of a second's fraction than the interval holds, in a text or a {@link Duration}: beyond the 9 Oracle
	 * holds at all, or beyond the type's precision, which Oracle rounds.
	 */
	record IntervalFraction(OracleScalar target, Object value, int digits, boolean beyondNine) implements Named {

		@Override
		public String message(Where where) {
			int scale = target.fractionalPrecision();
			if (beyondNine) {
				return subject(where, target, value) + "has " + digits + " digits of a second's fraction, beyond the 9"
						+ " Oracle holds: send at most " + scale;
			}
			return subject(where, target, value) + "has " + digits + " digits of a second's fraction, which Oracle"
					+ " would round, silently: send at most " + scale
					+ (value instanceof Duration ? ", rounding it in Java as it is meant" : "");
		}
	}

	/** More days or years than the interval's leading precision holds. */
	record IntervalBeyond(OracleScalar target, Object value, BigInteger amount) implements Named {

		@Override
		public String message(Where where) {
			String unit = target.isDayToSecond() ? " days" : " years";
			return subject(where, target, value) + "is " + amount + unit + ", more than it holds, up to "
					+ BigInteger.TEN.pow(target.leadingPrecision()).subtract(BigInteger.ONE) + unit;
		}
	}

	/** A {@link Period} with days, to a year-to-month interval, which does not hold them. */
	record PeriodWithDays(OracleScalar target, Period value) implements Named {

		@Override
		public String message(Where where) {
			return subject(where, target, value) + "has days, which an INTERVAL YEAR TO MONTH does not hold: send"
					+ " years and months only, or a Duration to an INTERVAL DAY TO SECOND";
		}
	}

	/** A value longer than its attribute's or element's declared length (#431), counted as {@code size}. */
	record TooLong(OracleScalar target, String size) implements Named {

		@Override
		public String message(Where where) {
			String expects = where instanceof Where.Parameter parameter && parameter.inBlock() ? "the block"
					: "the routine";
			return where.shown() + " is " + target.declaredWithArticle() + ", and the value has " + size
					+ ", more than it holds: shorten it in Java, as " + expects + " expects, or declare it longer";
		}
	}

	/**
	 * A character the database's character set has not, which Oracle would replace (#460); {@code target} is
	 * {@code null} for a block's parameter, which has no declared type.
	 */
	record CharacterNotHeld(OracleScalar target, String set, int codePoint, String instead) implements Named {

		@Override
		public String message(Where where) {
			String subject = target == null ? where.shown() + " goes in the database's character set, " + set
					: where.shown() + " is " + target.declaredWithArticle() + ", and the database's character set, "
							+ set;
			return subject + ", has no '" + new String(Character.toChars(codePoint)) + "' (U+"
					+ String.format(Locale.ROOT, "%04X", codePoint) + "): Oracle would put '" + instead + "' in its"
					+ " place, silently. Send it to an NVARCHAR2, an NCHAR or an NCLOB, which the national character"
					+ " set holds, or leave it out in Java";
		}
	}

	/** A parameter's or a stub's return value above the 32,767 bytes PL/SQL holds (#215, #605), and the LOB to declare instead. */
	record PlsqlSize(String type, String counted, long size, String lob) implements Named {

		@Override
		public String message(Where where) {
			String article = type.startsWith("N") ? "an " : "a ";
			return where.shown() + " is " + article + type + ", which PL/SQL holds up to 32,767 bytes" + counted
					+ ", and the value is " + String.format(Locale.ROOT, "%,d", size)
					+ (where instanceof Where.ReturnValue ? ": declare the function to return " : ": declare the parameter ")
					+ lob;
		}
	}

	/** {@code WHERE is AN INTERVAL ..., and 'text' } or {@code ..., and the Duration PT1S }, as an interval's refusal starts. */
	private static String subject(Where where, OracleScalar target, Object value) {
		String shown = value instanceof Duration duration ? "the Duration " + duration
				: value instanceof Period period ? "the Period " + period : "'" + value + "'";
		return where.shown() + " is " + target.withArticle() + ", and " + shown + " ";
	}
}
