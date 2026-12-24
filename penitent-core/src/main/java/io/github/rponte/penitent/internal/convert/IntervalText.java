package io.github.rponte.penitent.internal.convert;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Period;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text sent to an {@code INTERVAL}, read in Java (#199): the forms Oracle reads, its literal and ISO 8601, read as
 * it reads them, into a {@link Duration} or a {@link Period}; refused, saying how to write it, what Oracle would refuse
 * as the routine's error, in the session's language, and what it would lose without a word.
 *
 * <p>Measured on Oracle, the same on every session:
 *
 * <ul>
 * <li><b>{@code INTERVAL DAY TO SECOND}:</b> {@code [+|-]D HH:MI:SS[.F]}, as {@code +01 02:03:04.5}, hours up to 23,
 * minutes and seconds up to 59; and {@code [-]P[nD][T[nH][nM][n[.n]S]]}, as {@code P1DT2H3M4.5S}, in upper case, a
 * fraction only on the seconds, any field beyond its range carried into the next, as {@code PT26H};</li>
 * <li><b>{@code INTERVAL YEAR TO MONTH}:</b> {@code [+|-]Y-M}, as {@code 01-02}, months up to 11; and
 * {@code [-]P[nY][nM]}, as {@code P1Y2M}, months carried into years, as {@code P14M};</li>
 * <li>blanks at the ends, and between the sign and the number; an empty text is {@code NULL}.</li>
 * </ul>
 *
 * <p>Refused besides what Oracle refuses: days or a time sent to an {@code INTERVAL YEAR TO MONTH}, which Oracle drops,
 * so that {@code P1Y2M3D} would be a year and two months; and more digits of a second's fraction than the type's
 * precision, which Oracle rounds. More days or years than the leading precision holds is refused as Oracle refuses it,
 * before the call.
 */
final class IntervalText {

	private static final Pattern DAY_LITERAL = Pattern
			.compile(" *([+-])? *([0-9]+) +([0-9]+):([0-9]+):([0-9]+)(?:\\.([0-9]+))? *");

	private static final Pattern DAY_ISO = Pattern
			.compile(" *(-)?P(?:([0-9]+)D)?(?:T(?:([0-9]+)H)?(?:([0-9]+)M)?(?:([0-9]+)(?:\\.([0-9]+))?S)?)? *");

	private static final Pattern YEAR_LITERAL = Pattern.compile(" *([+-])? *([0-9]+) *- *([0-9]+) *");

	private static final Pattern YEAR_ISO = Pattern.compile(
			" *(-)?P(?:([0-9]+)Y)?(?:([0-9]+)M)?(?:([0-9]+)D)?(?:T(?:([0-9]+)H)?(?:([0-9]+)M)?(?:([0-9]+(?:\\.[0-9]+)?)S)?)? *");

	private static final BigInteger SECONDS_PER_DAY = BigInteger.valueOf(86_400);

	private IntervalText() {
	}

	/** {@code text} as a {@link Duration}, for {@code target}, an {@code INTERVAL DAY TO SECOND}; {@code null} if empty. */
	static Duration duration(String text, OracleScalar target, Where what) {
		if (text.isEmpty()) {
			return null;
		}
		Matcher literal = DAY_LITERAL.matcher(text);
		Matcher iso = DAY_ISO.matcher(text);
		boolean isLiteral = literal.matches();
		if (!isLiteral && !(iso.matches() && hasField(iso, 2, 6) && (!text.contains("T") || hasField(iso, 3, 5)))) {
			throw refused(what, target, text, "is not an interval read the same way everywhere: write it as Oracle's"
					+ " literal, as +01 02:03:04.5, or in ISO 8601, as P1DT2H3M4.5S, or send a Duration");
		}
		Matcher m = isLiteral ? literal : iso;
		boolean negative = m.group(1) != null && m.group(1).equals("-");
		BigInteger days = number(m.group(2));
		BigInteger hours = number(m.group(3));
		BigInteger minutes = number(m.group(4));
		BigInteger seconds = number(m.group(5));
		String fraction = m.group(6) == null ? "" : m.group(6);
		if (isLiteral && (hours.intValue() > 23 || hours.bitLength() > 31 || minutes.compareTo(BigInteger.valueOf(59)) > 0
				|| seconds.compareTo(BigInteger.valueOf(59)) > 0)) {
			throw refused(what, target, text, "has a field beyond its range: Oracle's literal takes hours up to 23,"
					+ " minutes and seconds up to 59; write a longer one in ISO 8601, as PT26H");
		}
		int scale = target.fractionalPrecision();
		String significant = fraction.replaceAll("0+$", "");
		if (fraction.length() > 9) {
			throw refused(what, target, text, "has " + fraction.length() + " digits of a second's fraction, beyond the 9"
					+ " Oracle holds: send at most " + scale);
		}
		if (significant.length() > scale) {
			throw refused(what, target, text, "has " + significant.length() + " digits of a second's fraction, which"
					+ " Oracle would round, silently: send at most " + scale);
		}
		BigInteger total = days.multiply(SECONDS_PER_DAY).add(hours.multiply(BigInteger.valueOf(3600)))
				.add(minutes.multiply(BigInteger.valueOf(60))).add(seconds);
		BigInteger wholeDays = total.divide(SECONDS_PER_DAY);
		int leading = target.leadingPrecision();
		if (wholeDays.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw refused(what, target, text, "is " + wholeDays + " days, more than it holds, up to "
					+ BigInteger.TEN.pow(leading).subtract(BigInteger.ONE) + " days");
		}
		Duration value = Duration.ofSeconds(total.longValueExact(), nanos(fraction));
		return negative ? value.negated() : value;
	}

	/** {@code text} as a {@link Period}, for {@code target}, an {@code INTERVAL YEAR TO MONTH}; {@code null} if empty. */
	static Period period(String text, OracleScalar target, Where what) {
		if (text.isEmpty()) {
			return null;
		}
		Matcher literal = YEAR_LITERAL.matcher(text);
		Matcher iso = YEAR_ISO.matcher(text);
		boolean isLiteral = literal.matches();
		if (!isLiteral && !(iso.matches() && hasField(iso, 2, 7) && (!text.contains("T") || hasField(iso, 5, 7)))) {
			throw refused(what, target, text, "is not an interval read the same way everywhere: write it as Oracle's"
					+ " literal, as 01-02, or in ISO 8601, as P1Y2M, or send a Period");
		}
		BigInteger years;
		BigInteger months;
		boolean negative;
		if (isLiteral) {
			negative = "-".equals(literal.group(1));
			years = number(literal.group(2));
			months = number(literal.group(3));
			if (months.compareTo(BigInteger.valueOf(11)) > 0) {
				throw refused(what, target, text, "has a month of " + months + ": Oracle's literal takes months up to"
						+ " 11; write 1-00 for a year, or P14M in ISO 8601");
			}
		} else {
			negative = iso.group(1) != null;
			boolean days = isNonZero(iso.group(4));
			boolean time = isNonZero(iso.group(5)) || isNonZero(iso.group(6)) || isNonZero(iso.group(7));
			if (days || time) {
				throw refused(what, target, text, "has " + (days && time ? "days and a time" : days ? "days" : "a time")
						+ ", which an INTERVAL YEAR TO MONTH does not hold, and Oracle would drop, silently: send years"
						+ " and months only, or a Duration to an INTERVAL DAY TO SECOND");
			}
			years = number(iso.group(2));
			months = number(iso.group(3));
		}
		BigInteger total = years.multiply(BigInteger.valueOf(12)).add(months);
		BigInteger wholeYears = total.divide(BigInteger.valueOf(12));
		int leading = target.leadingPrecision();
		if (wholeYears.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw refused(what, target, text, "is " + wholeYears + " years, more than it holds, up to "
					+ BigInteger.TEN.pow(leading).subtract(BigInteger.ONE) + " years");
		}
		// as Oracle stores it, and as it reads P14M: years, and the months below 12
		Period value = Period.of(wholeYears.intValueExact(), total.mod(BigInteger.valueOf(12)).intValueExact(), 0);
		return negative ? value.negated() : value;
	}

	/**
	 * A {@link Duration} sent to {@code target}, an {@code INTERVAL DAY TO SECOND}, checked by its precision (#203):
	 * Oracle rounded a fraction beyond it, refused more days as the routine's error, failed with {@code ORA-00600} in
	 * an attribute and closed the connection in an element.
	 */
	static Duration checked(Duration value, OracleScalar target, Where what) {
		String text = "the Duration " + value;
		int scale = target.fractionalPrecision();
		String fraction = String.format(java.util.Locale.ROOT, "%09d", value.abs().getNano()).replaceAll("0+$", "");
		if (fraction.length() > scale) {
			throw new PlsqlMappingException(what.shown() + " is " + target.withArticle() + ", and " + text + " has "
					+ fraction.length() + " digits of a second's fraction, which Oracle would round, silently: send at"
					+ " most " + scale + ", rounding it in Java as it is meant");
		}
		BigInteger days = BigInteger.valueOf(value.abs().getSeconds()).divide(SECONDS_PER_DAY);
		int leading = target.leadingPrecision();
		if (days.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw new PlsqlMappingException(what.shown() + " is " + target.withArticle() + ", and " + text + " is " + days
					+ " days, more than it holds, up to " + BigInteger.TEN.pow(leading).subtract(BigInteger.ONE)
					+ " days");
		}
		return value;
	}

	/**
	 * A {@link Period} sent to {@code target}, an {@code INTERVAL YEAR TO MONTH}, checked by its precision (#203), 12
	 * months or more as a year and the months left, as Oracle reads the text {@code P14M}: as it was, {@code P14M} was
	 * stored with 14 in the months, and 1200 months overflowed into {@code +00-55}.
	 */
	static Period checked(Period value, OracleScalar target, Where what) {
		String text = "the Period " + value;
		if (value.getDays() != 0) {
			throw new PlsqlMappingException(what.shown() + " is " + target.withArticle() + ", and " + text + " has days, which"
					+ " an INTERVAL YEAR TO MONTH does not hold: send years and months only, or a Duration to an"
					+ " INTERVAL DAY TO SECOND");
		}
		BigInteger total = BigInteger.valueOf(value.toTotalMonths());
		BigInteger years = total.abs().divide(BigInteger.valueOf(12));
		int leading = target.leadingPrecision();
		if (years.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw new PlsqlMappingException(what.shown() + " is " + target.withArticle() + ", and " + text + " is " + years
					+ " years, more than it holds, up to " + BigInteger.TEN.pow(leading).subtract(BigInteger.ONE)
					+ " years");
		}
		return value.normalized();
	}

	/** Whether one of the groups {@code from} to {@code to} is there: {@code P} alone, or {@code P1DT}, is no interval. */
	private static boolean hasField(Matcher m, int from, int to) {
		for (int group = from; group <= to; group++) {
			if (m.group(group) != null) {
				return true;
			}
		}
		return false;
	}

	private static boolean isNonZero(String number) {
		return number != null && !number.replace(".", "").replaceAll("0", "").isEmpty();
	}

	private static BigInteger number(String digits) {
		return digits == null ? BigInteger.ZERO : new BigInteger(digits);
	}

	private static int nanos(String fraction) {
		return fraction.isEmpty() ? 0 : Integer.parseInt((fraction + "000000000").substring(0, 9));
	}

	private static PlsqlMappingException refused(Where what, OracleScalar target, String text, String why) {
		return new PlsqlMappingException(what.shown() + " is " + target.withArticle() + ", and '" + text + "' " + why);
	}
}
