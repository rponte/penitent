package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A number into a {@code NUMBER(p,s)} where PL/SQL keeps its precision and scale (#659): an OBJECT's attribute, a
 * package RECORD's field, a {@code %ROWTYPE}'s column, a collection's element, an {@code INDEX BY}'s and a block's
 * scalar that declares it. Oracle rounds a value with more digits after the point than the scale, without an error,
 * and fails on one with more digits before it than {@code p - s}: Penitent refuses both before the call, naming where.
 * Trailing zeros lose nothing, and go. A routine's parameter keeps no precision, so any value goes, as PL/SQL has it.
 */
class NumberScaleTest extends OracleIntegrationTest {

	@PlsqlType("FIXTURE_SCALE_T")
	record Scale(BigDecimal amount, BigDecimal hundreds, BigDecimal whole, BigDecimal ratio, BigDecimal free) {
		static Scale amount(String amount) {
			return new Scale(new BigDecimal(amount), null, null, null, null);
		}
	}

	record Rec(BigDecimal amount) {
	}

	record RecOfDouble(Double amount) {
	}

	record Row(BigDecimal amount) {
	}

	@PlsqlPackage("FIXTURE_SCALE")
	interface Scales {
		String seen(Scale value);

		String seenRec(Rec value);

		@io.github.rponte.penitent.PlsqlRoutine("SEEN_REC")
		String seenRecOfDouble(RecOfDouble value);

		String seenRow(Row value);

		String seenList(List<BigDecimal> value);

		String seenAmounts(Map<Integer, BigDecimal> value);

		String seenFree(BigDecimal free);
	}

	interface Blocks {
		@PlsqlBlock("DECLARE n NUMBER(10,2) := :n; BEGIN :result := TO_CHAR(n, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,'''); END;")
		String amount(@PlsqlType("NUMBER(10,2)") BigDecimal n);
	}

	private final Scales scales = PlsqlPackages.create(Scales.class, DATA_SOURCE);

	@Test
	@DisplayName("a value within each declaration goes as it is, and a NUMBER without a scale takes any")
	void within() {
		assertThat(scales.seen(new Scale(new BigDecimal("1.55"), new BigDecimal("12300"), new BigDecimal("12345"),
				null, new BigDecimal("1.555")))).isEqualTo("1.55|12300|12345|null|1.555");
	}

	@Test
	@DisplayName("trailing zeros beyond the scale lose nothing, and go")
	void trailing_zeros() {
		assertThat(scales.seen(Scale.amount("1.5500"))).startsWith("1.55|");
		assertThat(scales.seenRec(new Rec(new BigDecimal("2.000")))).isEqualTo("2");
	}

	@Test
	@DisplayName("more digits after the point than the scale, which Oracle would round, refused naming the attribute")
	void more_scale_than_declared() {
		assertThatThrownBy(() -> scales.seen(Scale.amount("1.555"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("seen(Scale): AMOUNT of PENITENT_IT_CORE.FIXTURE_SCALE_T is a NUMBER(10,2), and 1.555 needs a"
						+ " scale of 3, beyond its 2: Oracle would round it, silently, where it is stored or assigned."
						+ " Round it in Java as it is meant, as value.setScale(2, RoundingMode.HALF_UP)");
	}

	@Test
	@DisplayName("more digits before the point than the precision leaves, refused naming the attribute")
	void more_integer_digits_than_declared() {
		assertThatThrownBy(() -> scales.seen(Scale.amount("123456789.5"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("seen(Scale): AMOUNT of PENITENT_IT_CORE.FIXTURE_SCALE_T is a NUMBER(10,2), and 123456789.5"
						+ " has 9 digits before the point, more than the 8 it holds: Oracle would refuse it where it is"
						+ " stored or assigned, with ORA-01438 or ORA-06502. Send a value it holds, or declare it larger");
	}

	@Test
	@DisplayName("a negative scale rounds to the left of the point: a value it would round refused, a multiple goes")
	void negative_scale() {
		assertThatThrownBy(() -> scales.seen(new Scale(null, new BigDecimal("12345"), null, null, null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("HUNDREDS of PENITENT_IT_CORE.FIXTURE_SCALE_T is a NUMBER(5,-2), and 12345 needs a"
						+ " scale of 0, beyond its -2");
		assertThat(scales.seen(new Scale(null, new BigDecimal("1234500"), null, null, null))).isEqualTo(
				"null|1234500|null|null|null");
	}

	@Test
	@DisplayName("an integer NUMBER(5) refuses a sixth digit, as it refuses a fraction")
	void integer_precision() {
		assertThatThrownBy(() -> scales.seen(new Scale(null, null, new BigDecimal("123456"), null, null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("WHOLE of PENITENT_IT_CORE.FIXTURE_SCALE_T is a NUMBER(5), and 123456 has 6 digits"
						+ " before the point, more than the 5 it holds");
	}

	@Test
	@DisplayName("a FLOAT(5), whose precision is binary, is not checked: 123.45 reaches the routine as it is")
	void float_binary_precision() {
		assertThat(scales.seen(new Scale(null, null, null, new BigDecimal("123.45"), null)))
				.isEqualTo("null|null|null|123.45|null");
	}

	@Test
	@DisplayName("a RECORD's field, a %ROWTYPE's column, a collection's element and an INDEX BY's refuse it too")
	void every_point() {
		assertThatThrownBy(() -> scales.seenRec(new Rec(new BigDecimal("1.555"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("AMOUNT");
		assertThatThrownBy(() -> scales.seenRow(new Row(new BigDecimal("1.555"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("AMOUNT");
		assertThatThrownBy(() -> scales.seenList(List.of(BigDecimal.ONE, new BigDecimal("1.555"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("an element of PENITENT_IT_CORE.FIXTURE_SCALE_LIST");
		assertThatThrownBy(() -> scales.seenAmounts(Map.of(7, new BigDecimal("1.555"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("NUMBER(10,2)");
	}

	@Test
	@DisplayName("a double is checked by the decimal it goes as: 1.555 refused, 1.5 goes")
	void a_double() {
		assertThat(scales.seenRecOfDouble(new RecOfDouble(1.5))).isEqualTo("1.5");
		assertThatThrownBy(() -> scales.seenRecOfDouble(new RecOfDouble(1.555)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("AMOUNT");
	}

	@Test
	@DisplayName("a routine's parameter keeps no precision: any value goes, as PL/SQL receives it")
	void a_parameter() {
		assertThat(scales.seenFree(new BigDecimal("1.555"))).isEqualTo("1.555");
	}

	@Test
	@DisplayName("a block's scalar declared NUMBER(10,2) with @PlsqlType refuses it too")
	void a_declared_block_scalar() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.amount(new BigDecimal("1.50"))).isEqualTo("1.5");
		assertThatThrownBy(() -> blocks.amount(new BigDecimal("1.555"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":n");
	}
}
