package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.SQLException;

import oracle.sql.NUMBER;

/**
 * The range of Oracle's {@code NUMBER}: a magnitude from {@code 1E-130} to just under {@code 1E+126}, besides 0. A
 * value beyond it is refused before it goes to the database, with the same message on every driver (#141).
 *
 * <p><b>Why the library checks it.</b> The driver refuses such a value while binding, so nothing is stored, but each
 * driver says it its own way: {@code ORA-17001: Internal error: Overflow Exception trying to bind}, SQLState
 * {@code 72000}, with driver 23; "Internal Error: Overflow Exception trying to bind", SQLState {@code 99999}, with
 * drivers 21 and 19; {@code ORA-17059} for an attribute of an OBJECT; and a bare {@code IllegalArgumentException},
 * "Overflow", for a {@code Double}, measured with every driver on 23ai, 21c and 19c. Checking here gives one message
 * that names the value and where it is.
 *
 * <p><b>The driver's own edges.</b> The check asks the driver's own conversion, {@code oracle.sql.NUMBER.toBytes},
 * which drivers 19, 21 and 23 do the same way, measured offline. So it refuses exactly what the driver would: the
 * edges are not simple, since the driver keeps 40 digits and drops the rest, so that {@code 9.} followed by 40 nines,
 * {@code E+125}, goes, and with 45 nines it overflows. Dropping the digits beyond 40 is Oracle's own rounding, which
 * a value with many digits, such as {@code 1/3}, relies on: it is not refused.
 *
 * <p><b>Only where the value becomes a {@code NUMBER}:</b> a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} holds a
 * magnitude up to about {@code 1.8E+308}, so the callers skip the check for those types, which they know. A
 * {@code NaN} or an infinity is its type's to refuse, {@code Family.requireFiniteBound}, and passes here.
 */
public final class OracleNumberLimits {

	private OracleNumberLimits() {
	}

	/**
	 * For a value of any type, as a caller holds it: a {@code BigDecimal}, a {@code BigInteger}, a {@code Double} or a
	 * {@code Float} is checked, and a {@code NaN} or an infinity refused, which no {@code NUMBER} holds (#570); an
	 * integer type always fits, and anything else is not a number, and passes.
	 *
	 * @throws ScalarCodec.ConversionException as {@link #requireWithin(BigDecimal)}
	 */
	public static void requireWithinIfNumber(Object value) {
		if (value instanceof BigDecimal decimal) {
			requireWithin(decimal);
		} else if (value instanceof BigInteger integer) {
			requireWithin(integer);
		} else if (value instanceof Double number) {
			requireFinite(number.doubleValue(), value);
			requireWithin(number.doubleValue());
		} else if (value instanceof Float number) {
			requireFinite(number.doubleValue(), value);
			requireWithin(number.doubleValue());
		}
	}

	/**
	 * A {@code NaN} or an infinity, for a {@code NUMBER}, refused with no context, as a parameter refuses it: an
	 * attribute's and an element's reached the driver, which failed with {@code Invalid Input Number} (#570).
	 */
	private static void requireFinite(double number, Object value) {
		if (!Double.isFinite(number)) {
			throw new Refusal.NotFinite(value).exception();
		}
	}

	/**
	 * @throws ScalarCodec.ConversionException with no context: whoever knows the parameter, the attribute or the
	 *         element adds it
	 */
	public static void requireWithin(BigDecimal value) {
		// the decimal exponent of its first digit: well inside, or well beyond, it is decided without the driver's
		// conversion, which made a byte[] for every value (#580); near an edge, where the driver's rounding to 39 or
		// 40 digits decides, the driver decides, as it did
		if (value.signum() == 0) {
			return;
		}
		int exponent = value.precision() - value.scale() - 1;
		if (exponent >= -129 && exponent <= 124) {
			return;
		}
		if (exponent >= 127 || exponent <= -133) {
			throw new Refusal.BeyondNumberRange(value).exception();
		}
		try {
			NUMBER.toBytes(value);
		} catch (SQLException e) {
			throw beyond(value, e);
		}
	}

	public static void requireWithin(BigInteger value) {
		// below 2^415, under 10^125, within; from 2^419, above 10^126, beyond: the driver decides between (#580)
		int bits = value.bitLength();
		if (bits <= 415) {
			return;
		}
		if (bits >= 420) {
			throw new Refusal.BeyondNumberRange(value).exception();
		}
		try {
			NUMBER.toBytes(value);
		} catch (SQLException e) {
			throw beyond(value, e);
		}
	}

	/** A finite {@code double}; {@code NaN} and the infinities are {@code requireFinite}'s. */
	public static void requireWithin(double value) {
		if (!Double.isFinite(value)) {
			return;
		}
		// as a BigDecimal's: well inside, or well beyond, decided here; near an edge, by the driver (#580)
		double magnitude = Math.abs(value);
		if (magnitude == 0 || (magnitude >= 1e-129 && magnitude <= 1e124)) {
			return;
		}
		if (magnitude >= 1e127 || magnitude <= 1e-133) {
			throw new Refusal.BeyondNumberRange(value).exception();
		}
		try {
			NUMBER.toBytes(value);
		} catch (SQLException e) {
			throw beyond(value, e);
		}
	}

	/** Whether the Oracle type, as the dictionary spells it, holds a magnitude beyond {@code NUMBER}'s. */
	public static boolean isBinaryFloatingPoint(String oracleType) {
		return oracleType != null && (oracleType.startsWith("BINARY_DOUBLE") || oracleType.startsWith("BINARY_FLOAT"));
	}

	private static ScalarCodec.ConversionException beyond(Object value, SQLException cause) {
		return new Refusal.BeyondNumberRange(value).exception(cause);
	}
}
