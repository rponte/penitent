package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.internal.convert.BooleanStrategy.NativeBoolean;
import io.github.rponte.penitent.internal.convert.BooleanStrategy.NumericFlag;
import io.github.rponte.penitent.internal.convert.BooleanStrategy.TextFlag;

/**
 * A boolean point's strategy (#457), resolved by its Oracle type and its {@code @PlsqlBoolean}: the rules
 * {@code BooleanConverter} applied to each value, which the strategy holds once.
 */
class BooleanStrategyTest {

	@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
	private static final Object SN = null;

	@PlsqlBoolean(trueValue = "1.0", falseValue = "-1")
	private static final Object NUMERIC = null;

	@PlsqlBoolean(nullAs = NullAs.TRUE)
	private static final Object NULL_AS_TRUE = null;

	@PlsqlBoolean(trueValue = "S")
	private static final Object TRUE_ONLY = null;

	private static PlsqlBoolean annotation(String field) {
		try {
			return BooleanStrategyTest.class.getDeclaredField(field).getAnnotation(PlsqlBoolean.class);
		} catch (NoSuchFieldException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("by type: a BOOLEAN native, a number numeric, a text, and any other type, a text")
	void by_type() {
		assertThat(BooleanStrategy.of(new OracleScalar("PL/SQL BOOLEAN", null, null, null), null))
				.isInstanceOf(NativeBoolean.class);
		assertThat(BooleanStrategy.of(new OracleScalar("NUMBER", null, null, null), null))
				.isInstanceOf(NumericFlag.class);
		assertThat(BooleanStrategy.of(new OracleScalar("PLS_INTEGER", null, null, null), null))
				.isInstanceOf(NumericFlag.class);
		assertThat(BooleanStrategy.of(new OracleScalar("VARCHAR2", null, null, null), null)).isInstanceOf(TextFlag.class);
		assertThat(BooleanStrategy.of(new OracleScalar("CLOB", null, null, null), null)).isInstanceOf(TextFlag.class);
	}

	@Test
	@DisplayName("a text: Y and N by default, the declared literals, a literal left out the type's; read ignoring case"
			+ " and blanks")
	void text() {
		TextFlag byDefault = BooleanStrategy.text(null);
		assertThat(byDefault.toDatabase(true)).isEqualTo("Y");
		assertThat(byDefault.toDatabase(false)).isEqualTo("N");
		assertThat(byDefault.fromDatabase(" y ")).isTrue();
		assertThat(byDefault.fromDatabase("N")).isFalse();

		TextFlag declared = BooleanStrategy.text(annotation("SN"));
		assertThat(declared.toDatabase(true)).isEqualTo("S");
		assertThat(declared.fromDatabase("s")).isTrue();
		assertThat(declared.fromDatabase("n")).isFalse();

		TextFlag trueOnly = BooleanStrategy.text(annotation("TRUE_ONLY"));
		assertThat(trueOnly.toDatabase(true)).isEqualTo("S");
		assertThat(trueOnly.toDatabase(false)).isEqualTo("N");
	}

	@Test
	@DisplayName("a number: 1 and 0 by default, the declared literals compared as numbers, from a number or its text")
	void number() {
		NumericFlag byDefault = BooleanStrategy.number(null);
		assertThat(byDefault.toDatabase(true)).isEqualTo(BigDecimal.ONE);
		assertThat(byDefault.toDatabase(false)).isEqualTo(BigDecimal.ZERO);
		assertThat(byDefault.fromDatabase(new BigDecimal("1.00"))).isTrue();
		assertThat(byDefault.fromDatabase("0")).isFalse();

		NumericFlag declared = BooleanStrategy.number(annotation("NUMERIC"));
		assertThat(declared.toDatabase(true)).isEqualTo(new BigDecimal("1.0"));
		assertThat(declared.fromDatabase(1)).isTrue();
		assertThat(declared.fromDatabase(" -1 ")).isFalse();
		assertThatThrownBy(() -> declared.fromDatabase(2)).isInstanceOf(ScalarCodec.ConversionException.class)
				.hasMessage("cannot convert '2' to boolean: expected '1.0' or '-1'. Use @PlsqlBoolean to declare other"
						+ " literals.");
	}

	@Test
	@DisplayName("a number read without scientific notation, at any scale: 1E+1 is 10, 1.000 is 1")
	void number_at_any_scale() {
		NumericFlag tens = new NumericFlag(BigDecimal.TEN, BigDecimal.ZERO, "10", "0", NullAs.NULL);
		assertThat(tens.fromDatabase(new BigDecimal("1E+1"))).isTrue();
		assertThat(BooleanStrategy.number(null).fromDatabase(new BigDecimal("1.000"))).isTrue();
		assertThatThrownBy(() -> tens.fromDatabase(new BigDecimal("1E+2")))
				.isInstanceOf(ScalarCodec.ConversionException.class).hasMessageContaining("cannot convert '100'");
	}

	@Test
	@DisplayName("a number's literal that is not a number cannot make its strategy")
	void number_with_a_literal_not_a_number() {
		assertThatThrownBy(() -> BooleanStrategy.number(annotation("SN")))
				.isInstanceOf(ScalarCodec.ConversionException.class)
				.hasMessage("the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a BOOLEAN: itself, or 1 and 0 where it comes back as a number; declared literals left aside")
	void native_boolean() {
		NativeBoolean strategy = BooleanStrategy.nativeBoolean(annotation("SN"));
		assertThat(strategy.toDatabase(true)).isEqualTo(true);
		assertThat(strategy.fromDatabase(Boolean.FALSE)).isFalse();
		assertThat(strategy.fromDatabase(BigDecimal.ONE)).isTrue();
		assertThat(strategy.fromDatabase(0)).isFalse();
		assertThat(strategy.nullAs()).isEqualTo(NullAs.FALSE);
	}

	@Test
	@DisplayName("a Boolean read is itself, whatever the strategy: a silent false would hide a real BOOLEAN")
	void a_boolean_read_as_it_is() {
		assertThat(BooleanStrategy.text(annotation("SN")).fromDatabase(Boolean.TRUE)).isTrue();
		assertThat(BooleanStrategy.number(null).fromDatabase(Boolean.TRUE)).isTrue();
	}

	@Test
	@DisplayName("NULL: null by default, or what nullAs says, alike for every strategy")
	void null_as() {
		assertThat(BooleanStrategy.text(null).ofNull()).isNull();
		assertThat(BooleanStrategy.text(annotation("SN")).ofNull()).isFalse();
		assertThat(BooleanStrategy.number(annotation("NULL_AS_TRUE")).ofNull()).isTrue();
		assertThat(BooleanStrategy.nativeBoolean(annotation("NULL_AS_TRUE")).ofNull()).isTrue();
	}

	@Test
	@DisplayName("a value that is neither literal is refused, naming both, rather than read as false")
	void neither_literal() {
		assertThatThrownBy(() -> BooleanStrategy.text(null).fromDatabase("X"))
				.isInstanceOf(ScalarCodec.ConversionException.class)
				.hasMessage("cannot convert 'X' to boolean: expected 'Y' or 'N'. Use @PlsqlBoolean to declare other"
						+ " literals.");
		assertThatThrownBy(() -> BooleanStrategy.nativeBoolean(null).fromDatabase("Y"))
				.isInstanceOf(ScalarCodec.ConversionException.class).hasMessageContaining("expected '1' or '0'");
	}
}
