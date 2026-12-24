package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The range of Oracle's {@code NUMBER}, a magnitude from {@code 1E-130} to just under {@code 1E+126}, besides 0, as the
 * driver's own conversion, {@code oracle.sql.NUMBER.toBytes}, draws it. The edges are measured offline with drivers 19,
 * 21 and 23, which agree; this test runs with whichever driver the build uses, so a driver that drew them otherwise
 * would show here.
 */
class OracleNumberLimitsTest {

	private static final String BEYOND = "is beyond the range of Oracle's NUMBER, whose magnitude goes from 1E-130 to just"
			+ " under 1E+126, besides 0: send a value within it, or declare the Oracle type BINARY_DOUBLE, which holds up"
			+ " to about 1.8E+308";

	private static BigDecimal nines(int count) {
		return new BigDecimal("9." + "9".repeat(count - 1) + "E+125");
	}

	@Test
	@DisplayName("the largest magnitudes: the driver keeps 40 digits, so up to 40 nines go, and 45 round up past the"
			+ " largest")
	void the_largest() {
		assertThatCode(() -> OracleNumberLimits.requireWithin(nines(38))).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(nines(40))).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(nines(40).negate())).doesNotThrowAnyException();
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(nines(45)))
				.isInstanceOf(ScalarCodec.ConversionException.class).hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(new BigDecimal("1E+126")))
				.isInstanceOf(ScalarCodec.ConversionException.class)
				.hasMessage("the value 1E+126 " + BEYOND)
				.hasCauseInstanceOf(java.sql.SQLException.class);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(new BigDecimal("-1E+200")))
				.hasMessage("the value -1E+200 " + BEYOND);
	}

	@Test
	@DisplayName("the smallest magnitude: 1E-130 goes, anything smaller but 0 does not")
	void the_smallest() {
		assertThatCode(() -> OracleNumberLimits.requireWithin(new BigDecimal("1E-130"))).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(new BigDecimal("-1E-130"))).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(BigDecimal.ZERO)).doesNotThrowAnyException();
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(new BigDecimal("9.9E-131"))).hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(new BigDecimal("1E-200")))
				.hasMessage("the value 1E-200 " + BEYOND);
	}

	@Test
	@DisplayName("digits beyond 40 are Oracle's rounding, not a range: they are not refused")
	void extra_digits() {
		assertThatCode(() -> OracleNumberLimits.requireWithin(new BigDecimal("12345678901234567890123456789012345678909")))
				.doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(BigDecimal.ONE.divide(BigDecimal.valueOf(3),
				new java.math.MathContext(100)))).as("1/3 with 100 digits").doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a BigInteger, by the same edges")
	void big_integer() {
		assertThatCode(() -> OracleNumberLimits.requireWithin(BigInteger.TEN.pow(125))).doesNotThrowAnyException();
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(BigInteger.TEN.pow(126))).hasMessageContaining(BEYOND);
	}

	@Test
	@DisplayName("a double, by the same edges; NaN and the infinities are requireFinite's, and pass here")
	void doubles() {
		assertThatCode(() -> OracleNumberLimits.requireWithin(1e125)).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(1e-130)).doesNotThrowAnyException();
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(1e126)).hasMessage("the value 1.0E126 " + BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(1e-131)).hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(Double.MAX_VALUE)).hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithin(Double.MIN_VALUE)).hasMessageContaining(BEYOND);
		assertThatCode(() -> OracleNumberLimits.requireWithin(Double.NaN)).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithin(Double.POSITIVE_INFINITY)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("for a value of any type: the decimal types and the floating point ones are checked; the integer types"
			+ " and a Float always fit; anything else, and null, passes")
	void dispatch() {
		assertThatThrownBy(() -> OracleNumberLimits.requireWithinIfNumber(new BigDecimal("1E+200")))
				.hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithinIfNumber(BigInteger.TEN.pow(200)))
				.hasMessageContaining(BEYOND);
		assertThatThrownBy(() -> OracleNumberLimits.requireWithinIfNumber(1e200)).hasMessageContaining(BEYOND);
		assertThatCode(() -> OracleNumberLimits.requireWithinIfNumber(Float.MAX_VALUE)).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithinIfNumber(Long.MAX_VALUE)).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithinIfNumber(Integer.MIN_VALUE)).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithinIfNumber("1E+200")).doesNotThrowAnyException();
		assertThatCode(() -> OracleNumberLimits.requireWithinIfNumber(null)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("the types that hold more than a NUMBER, as the dictionary spells them, with or without a precision")
	void binary_floating_point() {
		assertThat(OracleNumberLimits.isBinaryFloatingPoint("BINARY_DOUBLE")).isTrue();
		assertThat(OracleNumberLimits.isBinaryFloatingPoint("BINARY_FLOAT")).isTrue();
		assertThat(OracleNumberLimits.isBinaryFloatingPoint("NUMBER")).isFalse();
		assertThat(OracleNumberLimits.isBinaryFloatingPoint("FLOAT")).isFalse();
		assertThat(OracleNumberLimits.isBinaryFloatingPoint(null)).isFalse();
	}

	/** Whether the driver's own conversion refuses {@code value}: the oracle of the checks that do not call it (#580). */
	private static boolean driverRefuses(Object value) {
		try {
			if (value instanceof BigDecimal decimal) {
				oracle.sql.NUMBER.toBytes(decimal);
			} else if (value instanceof BigInteger integer) {
				oracle.sql.NUMBER.toBytes(integer);
			} else {
				oracle.sql.NUMBER.toBytes(((Number) value).doubleValue());
			}
			return false;
		} catch (java.sql.SQLException e) {
			return true;
		}
	}

	private static boolean refused(Object value) {
		try {
			OracleNumberLimits.requireWithinIfNumber(value);
			return false;
		} catch (ScalarCodec.ConversionException e) {
			return true;
		}
	}

	@Test
	@DisplayName("BigDecimals of every exponent around both edges and of 1 to 45 digits, and BigIntegers around 10^126 and 2^415: refused exactly as the driver's conversion refuses them")
	void same_as_the_driver_for_decimals_and_integers() {
		java.util.List<Object> values = new java.util.ArrayList<>();
		java.util.Random random = new java.util.Random(580);
		for (int exponent = -140; exponent <= 136; exponent++) {
			for (int digits : new int[] { 1, 2, 3, 20, 38, 39, 40, 41, 42, 45 }) {
				String nines = "9".repeat(digits);
				String one = "1" + "0".repeat(digits - 1);
				StringBuilder any = new StringBuilder().append(1 + random.nextInt(9));
				for (int i = 1; i < digits; i++) {
					any.append(random.nextInt(10));
				}
				for (String mantissa : new String[] { nines, one, any.toString(), "5".repeat(digits) }) {
					BigDecimal value = new BigDecimal(new BigInteger(mantissa), digits - 1 - exponent);
					values.add(value);
					values.add(value.negate());
				}
			}
		}
		for (int power = 118; power <= 130; power++) {
			BigInteger ten = BigInteger.TEN.pow(power);
			values.add(ten);
			values.add(ten.subtract(BigInteger.ONE));
			values.add(ten.add(BigInteger.ONE));
			values.add(ten.negate());
		}
		for (int bits = 405; bits <= 425; bits++) {
			values.add(BigInteger.ONE.shiftLeft(bits));
			values.add(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
		}
		values.add(BigDecimal.ZERO);
		values.add(BigInteger.ZERO);
		for (Object value : values) {
			assertThat(refused(value)).as(value.getClass().getSimpleName() + " " + value).isEqualTo(driverRefuses(value));
		}
	}

	@Test
	@DisplayName("doubles and floats around both edges, every power of ten between, and the floats' extremes: refused exactly as the driver's conversion refuses them")
	void same_as_the_driver_for_doubles() {
		java.util.List<Object> values = new java.util.ArrayList<>();
		for (double edge : new double[] { 1e-133, 1e-132, 1e-131, 1e-130, 1e-129, 1e124, 1e125, 1e126, 1e127 }) {
			double up = edge;
			double down = edge;
			for (int step = 0; step < 2000; step++) {
				values.add(up);
				values.add(-down);
				up = Math.nextUp(up);
				down = Math.nextDown(down);
			}
		}
		for (int power = -330; power <= 308; power++) {
			values.add(Double.parseDouble("1e" + power));
			values.add(Double.parseDouble("9.999999999999999e" + power));
		}
		values.add(Double.MIN_VALUE);
		values.add(Double.MIN_NORMAL);
		values.add(Double.MAX_VALUE);
		values.add(0.0d);
		values.add(-0.0d);
		values.add(Float.MIN_VALUE);
		values.add(Float.MAX_VALUE);
		values.add(-Float.MAX_VALUE);
		values.add(1.1f);
		for (Object value : values) {
			if (value instanceof Double d && !Double.isFinite(d)) {
				continue;
			}
			assertThat(refused(value)).as(value.getClass().getSimpleName() + " " + value).isEqualTo(driverRefuses(value));
		}
	}
}
