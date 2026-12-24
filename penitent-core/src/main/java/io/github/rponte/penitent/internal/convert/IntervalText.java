package io.github.rponte.penitent.internal.convert;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Period;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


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

	private static final long SECONDS_PER_DAY_LONG = 86_400;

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
			throw new Refusal.IntervalNotRead(target, text).exception(what);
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
			throw new Refusal.IntervalFieldRange(target, text).exception(what);
		}
		int scale = target.fractionalPrecision();
		String significant = fraction.replaceAll("0+$", "");
		if (fraction.length() > 9) {
			throw new Refusal.IntervalFraction(target, text, fraction.length(), true).exception(what);
		}
		if (significant.length() > scale) {
			throw new Refusal.IntervalFraction(target, text, significant.length(), false).exception(what);
		}
		BigInteger total = days.multiply(SECONDS_PER_DAY).add(hours.multiply(BigInteger.valueOf(3600)))
				.add(minutes.multiply(BigInteger.valueOf(60))).add(seconds);
		BigInteger wholeDays = total.divide(SECONDS_PER_DAY);
		int leading = target.leadingPrecision();
		if (wholeDays.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw new Refusal.IntervalBeyond(target, text, wholeDays).exception(what);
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
			throw new Refusal.IntervalNotRead(target, text).exception(what);
		}
		BigInteger years;
		BigInteger months;
		boolean negative;
		if (isLiteral) {
			negative = "-".equals(literal.group(1));
			years = number(literal.group(2));
			months = number(literal.group(3));
			if (months.compareTo(BigInteger.valueOf(11)) > 0) {
				throw new Refusal.IntervalMonth(target, text, months).exception(what);
			}
		} else {
			negative = iso.group(1) != null;
			boolean days = isNonZero(iso.group(4));
			boolean time = isNonZero(iso.group(5)) || isNonZero(iso.group(6)) || isNonZero(iso.group(7));
			if (days || time) {
				throw new Refusal.IntervalDaysOrTime(target, text, days, time).exception(what);
			}
			years = number(iso.group(2));
			months = number(iso.group(3));
		}
		BigInteger total = years.multiply(BigInteger.valueOf(12)).add(months);
		BigInteger wholeYears = total.divide(BigInteger.valueOf(12));
		int leading = target.leadingPrecision();
		if (wholeYears.compareTo(BigInteger.TEN.pow(leading)) >= 0) {
			throw new Refusal.IntervalBeyond(target, text, wholeYears).exception(what);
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
		// a positive one as it is, with nothing made: abs() makes a Duration, and a BigInteger the days (#580)
		Duration magnitude = value.isNegative() ? value.abs() : value;
		int digits = fractionDigits(magnitude.getNano());
		if (digits > target.fractionalPrecision()) {
			throw new Refusal.IntervalFraction(target, value, digits, false).exception(what);
		}
		if (beyond(magnitude.getSeconds() / SECONDS_PER_DAY_LONG, target.leadingPrecision())) {
			BigInteger days = BigInteger.valueOf(magnitude.getSeconds()).divide(SECONDS_PER_DAY);
			throw new Refusal.IntervalBeyond(target, value, days).exception(what);
		}
		return value;
	}

	/** Whether {@code whole}, days or years, not negative, has more digits than {@code leading} holds. */
	private static boolean beyond(long whole, int leading) {
		if (leading >= 18) {
			// beyond what a long's powers of ten hold, as no Oracle interval's precision is
			return BigInteger.valueOf(whole).compareTo(BigInteger.TEN.pow(leading)) >= 0;
		}
		long limit = 1;
		for (int i = 0; i < leading; i++) {
			limit *= 10;
		}
		return whole >= limit;
	}

	/**
	 * A {@link Period} sent to {@code target}, an {@code INTERVAL YEAR TO MONTH}, checked by its precision (#203), 12
	 * months or more as a year and the months left, as Oracle reads the text {@code P14M}: as it was, {@code P14M} was
	 * stored with 14 in the months, and 1200 months overflowed into {@code +00-55}.
	 */
	static Period checked(Period value, OracleScalar target, Where what) {
		if (value.getDays() != 0) {
			throw new Refusal.PeriodWithDays(target, value).exception(what);
		}
		// a Period's months, at most about 2^31 * 13, a long's without a BigInteger (#580)
		long years = Math.abs(value.toTotalMonths()) / 12;
		if (beyond(years, target.leadingPrecision())) {
			throw new Refusal.IntervalBeyond(target, value, BigInteger.valueOf(years)).exception(what);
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

	/** The digits of a second's fraction of {@code nanos}, its trailing zeros left out: 0 for none, 9 for 1. */
	static int fractionDigits(int nanos) {
		if (nanos == 0) {
			return 0;
		}
		int digits = 9;
		while (nanos % 10 == 0) {
			nanos /= 10;
			digits--;
		}
		return digits;
	}
}
