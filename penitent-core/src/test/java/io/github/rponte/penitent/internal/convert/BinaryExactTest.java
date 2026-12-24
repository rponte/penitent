package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A value sent to a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}, binary floating point, which holds a decimal only
 * approximately (#508): it goes, as the type's own {@code double} or {@code float}, when the type holds it exactly,
 * or when it is the shortest decimal of the value the type holds, as {@code 0.1}, which is what the routine would get
 * from a literal; it is refused otherwise, as an identifier of 18 digits whose last ones would change.
 */
class BinaryExactTest {

	static final OracleScalar DOUBLE = OracleScalar.of("BINARY_DOUBLE");

	static final OracleScalar FLOAT = OracleScalar.of("BINARY_FLOAT");

	static Object sent(Object value, OracleScalar target) {
		return TextConversions.toSend(value, target, new Where.Parameter("P_VALUE", "PKG.F"));
	}

	@Test
	@DisplayName("to a BINARY_DOUBLE, a value it holds goes as that double, whatever the Java type")
	void double_takes_what_it_holds() {
		assertThat(sent(9_007_199_254_740_992L, DOUBLE)).isEqualTo(9_007_199_254_740_992d);
		assertThat(sent(1L << 60, DOUBLE)).isEqualTo((double) (1L << 60));
		assertThat(sent(-9_007_199_254_740_992L, DOUBLE)).isEqualTo(-9_007_199_254_740_992d);
		assertThat(sent(Long.MIN_VALUE, DOUBLE)).isEqualTo((double) Long.MIN_VALUE);
		assertThat(sent(Integer.MAX_VALUE, DOUBLE)).isEqualTo((double) Integer.MAX_VALUE);
		assertThat(sent((short) 7, DOUBLE)).isEqualTo(7d);
		assertThat(sent((byte) -3, DOUBLE)).isEqualTo(-3d);
		assertThat(sent(new BigInteger("9007199254740992"), DOUBLE)).isEqualTo(9_007_199_254_740_992d);
		assertThat(sent(new BigDecimal("0.1"), DOUBLE)).isEqualTo(0.1d);
		assertThat(sent(new BigDecimal("42.50"), DOUBLE)).isEqualTo(42.5d);
		assertThat(sent(new BigDecimal("1.7976931348623157E+308"), DOUBLE)).isEqualTo(Double.MAX_VALUE);
		assertThat(sent(new BigDecimal("4.9E-324"), DOUBLE)).isEqualTo(Double.MIN_VALUE);
		assertThat(sent(new BigDecimal("0.000"), DOUBLE)).isEqualTo(0d);
		assertThat(sent(" 1.5 ", DOUBLE)).isEqualTo(1.5d);
		assertThat(sent(0.1d, DOUBLE)).isEqualTo(0.1d);
		assertThat(sent(0.1f, DOUBLE)).isEqualTo((double) 0.1f);
		assertThat((Double) sent(Double.NaN, DOUBLE)).isNaN();
		assertThat((Double) sent(Float.NaN, DOUBLE)).isNaN();
		assertThat(sent(Float.NEGATIVE_INFINITY, DOUBLE)).isEqualTo(Double.NEGATIVE_INFINITY);
	}

	@Test
	@DisplayName("to a BINARY_FLOAT, a value it holds goes as that float, a double's shortest decimal included")
	void float_takes_what_it_holds() {
		assertThat(sent(16_777_216, FLOAT)).isEqualTo(16_777_216f);
		assertThat(sent(-16_777_216L, FLOAT)).isEqualTo(-16_777_216f);
		assertThat(sent(1L << 40, FLOAT)).isEqualTo((float) (1L << 40));
		assertThat(sent(42L, FLOAT)).isEqualTo(42f);
		assertThat(sent(new BigDecimal("0.1"), FLOAT)).isEqualTo(0.1f);
		assertThat(sent(new BigDecimal("3.4028235E+38"), FLOAT)).isEqualTo(Float.MAX_VALUE);
		assertThat(sent(new BigDecimal("1.4E-45"), FLOAT)).isEqualTo(Float.MIN_VALUE);
		assertThat(sent("2.5", FLOAT)).isEqualTo(2.5f);
		assertThat(sent(0.1d, FLOAT)).isEqualTo(0.1f);
		assertThat(sent(0.5d, FLOAT)).isEqualTo(0.5f);
		assertThat(sent((double) 0.1f, FLOAT)).isEqualTo(0.1f);
		assertThat(sent(0.1f, FLOAT)).isEqualTo(0.1f);
		assertThat((Float) sent(Double.NaN, FLOAT)).isNaN();
		assertThat(sent(Double.POSITIVE_INFINITY, FLOAT)).isEqualTo(Float.POSITIVE_INFINITY);
		assertThat(sent(-0.0d, FLOAT)).isEqualTo(-0.0f);
	}

	@Test
	@DisplayName("to a BINARY_DOUBLE, a value it does not hold is refused, naming what it would arrive as")
	void double_refuses_what_it_does_not_hold() {
		assertRefused(9_007_199_254_740_993L, DOUBLE, "9007199254740993", "9007199254740992");
		assertRefused(123_456_789_012_345_678L, DOUBLE, "123456789012345678", "123456789012345680");
		assertRefused(Long.MAX_VALUE, DOUBLE, "9223372036854775807", "9223372036854776000");
		assertRefused(new BigInteger("9007199254740993"), DOUBLE, "9007199254740993", "9007199254740992");
		assertRefused(new BigDecimal("12345678901234567.89"), DOUBLE, "12345678901234567.89", "12345678901234568");
		assertRefused(new BigDecimal("0.10000000000000001"), DOUBLE, "0.10000000000000001", "0.1");
		assertRefused("9007199254740993", DOUBLE, "9007199254740993", "9007199254740992");
		assertRefused(new BigDecimal("1E+400"), DOUBLE, "1E+400", "Infinity");
		assertRefused(new BigDecimal("1E-400"), DOUBLE, "1E-400", "0");
	}

	@Test
	@DisplayName("to a BINARY_FLOAT, a value it does not hold is refused, a double's included")
	void float_refuses_what_it_does_not_hold() {
		assertRefused(16_777_217, FLOAT, "16777217", "16777216");
		assertRefused(16_777_217L, FLOAT, "16777217", "16777216");
		assertRefused(new BigDecimal("1.23456789"), FLOAT, "1.23456789", "1.2345679");
		assertRefused(1e300d, FLOAT, "1E+300", "Infinity");
		assertRefused(16_777_217d, FLOAT, "16777217", "16777216");
		assertRefused(1.23456789d, FLOAT, "1.23456789", "1.2345679");
		assertRefused(1e-50d, FLOAT, "1E-50", "0");
		assertRefused(new BigDecimal("3.5E+38"), FLOAT, "3.5E+38", "Infinity");
	}

	@Test
	@DisplayName("the refusal names the parameter, the type, the value, what it would arrive as, and the ways out")
	void the_message() {
		assertThatThrownBy(() -> sent(9_007_199_254_740_993L, DOUBLE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("P_VALUE of PKG.F is a BINARY_DOUBLE, binary floating point, which does not hold"
						+ " 9007199254740993 and would get 9007199254740992 instead, silently: send a Double, as"
						+ " value.doubleValue(), if the approximation is meant, or declare it a NUMBER in PL/SQL, if it"
						+ " is the application's");
		assertThatThrownBy(() -> sent(new BigDecimal("1.23456789"), FLOAT))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("P_VALUE of PKG.F is a BINARY_FLOAT, binary floating point, which does not hold"
						+ " 1.23456789 and would get 1.2345679 instead, silently: send a Float, as"
						+ " value.floatValue(), if the approximation is meant, or declare it a NUMBER in PL/SQL, if it"
						+ " is the application's");
	}

	@Test
	@DisplayName("every double and every float, written as Java writes it, goes as that value, and one digit more does not")
	void what_java_writes_goes() {
		// before Java 19, Double.toString and Float.toString wrote a longer decimal now and then (JDK-4511638): what
		// the type holds is the same, and the rule, written in BinaryFloatingPoint, does not depend on the JVM
		boolean shortest = Runtime.version().feature() >= 19;
		java.util.SplittableRandom random = new java.util.SplittableRandom(508);
		for (int i = 0; i < 200_000; i++) {
			double d = Double.longBitsToDouble(random.nextLong());
			float f = Float.intBitsToFloat(random.nextInt());
			if (Double.isFinite(d) && shortest) {
				assertThat(sent(new BigDecimal(Double.toString(d)), DOUBLE)).as("%s", d).isEqualTo(d);
				assertThat(sent(new BigDecimal(d), DOUBLE)).as("%s exactly", d).isEqualTo(d);
				BigDecimal off = new BigDecimal(Double.toString(d)).add(new BigDecimal(d).ulp().movePointLeft(1));
				if (off.doubleValue() == d && off.compareTo(new BigDecimal(d)) != 0) {
					assertThatThrownBy(() -> sent(off, DOUBLE)).as("%s", off).isInstanceOf(PlsqlMappingException.class);
				}
			}
			if (Float.isFinite(f)) {
				if (shortest) {
					assertThat(sent(new BigDecimal(Float.toString(f)), FLOAT)).as("%s", f).isEqualTo(f);
				}
				assertThat(sent((double) f, FLOAT)).as("%s as a double", f).isEqualTo(f);
				assertThat(sent(f, DOUBLE)).as("%s to a double", f).isEqualTo((double) f);
			}
			long whole = random.nextLong() >> random.nextInt(64);
			Object toDouble = attempt(whole, DOUBLE);
			assertThat(toDouble == null).as("%s", whole)
					.isEqualTo((long) (double) whole != whole && whole != Long.MIN_VALUE
							&& BinaryFloatingPoint.shortest(new BigDecimal((double) whole), true)
									.compareTo(BigDecimal.valueOf(whole)) != 0);
		}
	}

	/** {@code null} when refused. */
	static Object attempt(Object value, OracleScalar target) {
		try {
			return sent(value, target);
		} catch (PlsqlMappingException e) {
			return null;
		}
	}

	static void assertRefused(Object value, OracleScalar target, String shown, String arrives) {
		assertThatThrownBy(() -> sent(value, target))
				.as("%s %s to %s", value.getClass().getSimpleName(), value, target.type())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("which does not hold " + shown + " and would get " + arrives + " instead");
	}
}
