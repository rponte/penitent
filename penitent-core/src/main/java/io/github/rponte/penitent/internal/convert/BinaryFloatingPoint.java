package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;


/**
 * A number sent to a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}, as the {@code double} or the {@code float} the
 * type holds (#508). Binary floating point holds a decimal only approximately: a {@code BINARY_DOUBLE} whole numbers
 * up to 2⁵³ and about 15 to 17 significant digits, a {@code BINARY_FLOAT} whole numbers up to 2²⁴ and about 7. A
 * value goes when the type holds it exactly, or when it is the shortest decimal of the value the type holds, as
 * {@code 0.1}: what the routine would get from that literal, and what a {@code Double} or a {@code Float} prints. Any
 * other is refused, as it would arrive as another value, silently: {@code 9007199254740993} as
 * {@code 9007199254740992}, {@code 1e300} in a {@code BINARY_FLOAT} as an infinity.
 *
 * <p>Converted in Java, the value also goes as the driver takes it on every path: an OBJECT's attribute and a
 * collection's element of these types take only a {@code Double}, or a {@code Float}, and failed in the driver with
 * any other number, {@code 42} included.
 */
public final class BinaryFloatingPoint {

	/** The shortest decimal of a {@code double} has at most 17 significant digits, of a {@code float} 9. */
	private static final MathContext[] DIGITS = new MathContext[18];

	static {
		for (int i = 1; i < DIGITS.length; i++) {
			DIGITS[i] = new MathContext(i, RoundingMode.HALF_EVEN);
		}
	}

	/** The digits a value is cut to before it is rounded to at most 17: two more, as {@link #rounded} needs. */
	private static final MathContext CUT = new MathContext(19, RoundingMode.DOWN);

	private static final long DOUBLE_WHOLE = 1L << 53;

	private static final long FLOAT_WHOLE = 1L << 24;

	private BinaryFloatingPoint() {
	}

	/**
	 * {@code value} as {@code target}'s {@code Double} or {@code Float}, when {@code target} is a {@code BINARY_DOUBLE}
	 * or a {@code BINARY_FLOAT} and {@code value} a number; otherwise {@code value} as it is. Refused, naming
	 * {@code what}, when the type does not hold the value.
	 */
	public static Object sent(Object value, OracleScalar target, Where what) {
		if (!(value instanceof Number number) || target == null || !target.isBinaryFloatingPoint()) {
			return value;
		}
		boolean single = target.isBinaryFloat();
		// not a conditional expression, which would unbox both to a double
		Number held;
		if (single) {
			held = asFloat(number);
		} else {
			held = asDouble(number);
		}
		if (held == null) {
			throw new Refusal.NotExactBinary(target, number).exception(what);
		}
		return held;
	}

	/**
	 * {@code encoded}, an attribute's or an element's value as encoded, as the {@code Double} or the {@code Float} the
	 * {@code BINARY_DOUBLE} or the {@code BINARY_FLOAT} {@code oracleType} holds: a number, already one, or a flag's
	 * literal, the text {@code 1} of a {@code Boolean}, which the driver refused in an attribute or an element.
	 * Refused when the type does not hold the literal, as {@code 1.1} for a {@code BINARY_FLOAT}.
	 */
	public static Object encoded(Object encoded, String oracleType) {
		Number number;
		if (encoded instanceof Number value) {
			number = value;
		} else if (encoded instanceof CharSequence text) {
			try {
				number = new BigDecimal(text.toString().strip());
			} catch (NumberFormatException e) {
				return encoded;
			}
		} else {
			return encoded;
		}
		boolean single = oracleType.startsWith("BINARY_FLOAT");
		Number held;
		if (single) {
			held = asFloat(number);
		} else {
			held = asDouble(number);
		}
		if (held == null) {
			throw new Refusal.NotHeldEncoded(encoded, number, single).exception();
		}
		return held;
	}

	/** The {@code Double} a {@code BINARY_DOUBLE} holds {@code number} as, or {@code null} for none. */
	private static Double asDouble(Number number) {
		if (number instanceof Double d) {
			return d;
		}
		if (number instanceof Float f) {
			// every float is a double
			return (double) f;
		}
		if (isWhole(number)) {
			long whole = number.longValue();
			if (-DOUBLE_WHOLE <= whole && whole <= DOUBLE_WHOLE) {
				return (double) whole;
			}
		}
		BigDecimal decimal = decimal(number);
		double d = decimal.doubleValue();
		if (!Double.isFinite(d)) {
			return null;
		}
		return exactOrShortest(decimal, new BigDecimal(d), true) ? d : null;
	}

	/** The {@code Float} a {@code BINARY_FLOAT} holds {@code number} as, or {@code null} for none. */
	private static Float asFloat(Number number) {
		if (number instanceof Float f) {
			return f;
		}
		if (number instanceof Double d && (!Double.isFinite(d) || (double) (float) (double) d == d)) {
			// NaN, an infinity, or a double that is a float, exactly, a negative zero included
			return (float) (double) d;
		}
		if (isWhole(number)) {
			long whole = number.longValue();
			if (-FLOAT_WHOLE <= whole && whole <= FLOAT_WHOLE) {
				return (float) whole;
			}
		}
		BigDecimal decimal = decimal(number);
		// a double rounded once, to the nearest float, and not through its decimal; a negative zero keeps its sign
		float f = number instanceof Double d ? (float) (double) d : decimal.floatValue();
		if (!Float.isFinite(f)) {
			return null;
		}
		return exactOrShortest(decimal, new BigDecimal(f), false) ? f : null;
	}

	/**
	 * Whether {@code decimal} is {@code held}, the binary value it is rounded to, exactly, or its shortest decimal,
	 * which is what reads back.
	 */
	private static boolean exactOrShortest(BigDecimal decimal, BigDecimal held, boolean wide) {
		if (decimal.compareTo(held) == 0) {
			return true;
		}
		BigDecimal shortest = shortest(held, wide);
		// Java writes two digits at least, 4.9E-324 for the least double, whose shortest is 5E-324
		return decimal.compareTo(shortest) == 0
				|| shortest.precision() == 1 && decimal.compareTo(held.round(DIGITS[2])) == 0;
	}

	/**
	 * The decimal of fewest significant digits that is rounded to {@code held}, the nearest of them if two: what
	 * {@code Double.toString} and {@code Float.toString} write from Java 19 on, written here so that it does not depend
	 * on the JVM. Rounded to {@code n} digits, the nearest such decimal may fall just outside the value's interval, at
	 * a power of two, where the interval below is half the one above: the next one up is tried too.
	 */
	static BigDecimal shortest(BigDecimal held, boolean wide) {
		if (held.signum() == 0) {
			return BigDecimal.ZERO;
		}
		// held is a double's or a float's exact value, which its doubleValue gives back exactly
		double value = held.doubleValue();
		BigDecimal cut = rounded(held);
		int most = wide ? 17 : 9;
		for (int n = 1; n <= most; n++) {
			BigDecimal nearest = cut.round(DIGITS[n]);
			if (roundsTo(nearest, value, wide)) {
				return nearest;
			}
			BigDecimal step = nearest.ulp();
			BigDecimal other = cut.compareTo(nearest) > 0 ? nearest.add(step) : nearest.subtract(step);
			if (roundsTo(other, value, wide)) {
				return other;
			}
		}
		return held;
	}

	/**
	 * {@code exact} cut to 19 significant digits, toward zero, with a 20th digit 1 when anything was cut. Rounded to 17
	 * digits or fewer, or compared with a decimal of 19 digits or fewer, it gives what {@code exact} gives: both lie
	 * strictly between the same two decimals of 19 digits, and the halfway point of every such rounding is one of
	 * them. A double's exact value has up to 767 digits, which each rounding went through (#714).
	 */
	private static BigDecimal rounded(BigDecimal exact) {
		if (exact.precision() <= CUT.getPrecision()) {
			return exact;
		}
		BigDecimal cut = exact.round(CUT);
		if (cut.compareTo(exact) == 0) {
			return cut;
		}
		// away from zero, where what was cut lies
		BigDecimal rest = cut.ulp().movePointLeft(1);
		return exact.signum() > 0 ? cut.add(rest) : cut.subtract(rest);
	}

	/**
	 * Whether {@code decimal} is rounded to {@code value}, compared as binary values: as decimals, each candidate's
	 * exact value took hundreds of digits at the ends of the range (#714). Near the largest value, a decimal may be
	 * rounded to an infinity, which is no finite value.
	 */
	private static boolean roundsTo(BigDecimal decimal, double value, boolean wide) {
		double rounded = wide ? decimal.doubleValue() : decimal.floatValue();
		return rounded == value;
	}

	/** What {@code number} would arrive as, written as {@link #shown} writes a value. */
	static String arrival(Number number, boolean single) {
		double approximated = single
				? (number instanceof Double d ? (float) (double) d : decimal(number).floatValue())
				: decimal(number).doubleValue();
		if (Double.isInfinite(approximated)) {
			return approximated > 0 ? "Infinity" : "-Infinity";
		}
		return written(shortest(new BigDecimal(approximated), !single));
	}

	/** A value as a decimal, plain unless its exponent is large: {@code 16777217}, {@code 1E+300}. */
	static String shown(Number number) {
		return written(decimal(number));
	}

	private static String written(BigDecimal decimal) {
		BigDecimal stripped = decimal.signum() == 0 ? BigDecimal.ZERO : decimal.stripTrailingZeros();
		return Math.abs(stripped.scale()) <= 20 ? stripped.toPlainString() : stripped.toString();
	}

	private static boolean isWhole(Number number) {
		return number instanceof Long || number instanceof Integer || number instanceof Short
				|| number instanceof Byte;
	}

	/** A finite number as a {@code BigDecimal}: a {@code Double} or a {@code Float} as its shortest decimal. */
	private static BigDecimal decimal(Number number) {
		if (number instanceof BigDecimal decimal) {
			return decimal;
		}
		if (number instanceof BigInteger integer) {
			return new BigDecimal(integer);
		}
		if (number instanceof Double d) {
			return shortest(new BigDecimal(d), true);
		}
		if (number instanceof Float f) {
			return shortest(new BigDecimal(f), false);
		}
		if (isWhole(number)) {
			return BigDecimal.valueOf(number.longValue());
		}
		return new BigDecimal(number.toString());
	}
}
