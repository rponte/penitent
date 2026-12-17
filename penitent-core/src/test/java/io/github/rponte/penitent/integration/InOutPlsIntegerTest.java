package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * An {@code IN OUT} of {@code PLS_INTEGER}, {@code BINARY_INTEGER} and their subtypes (#484, #488): a value goes in and
 * comes back, and a subtype's {@code NOT NULL} and range are checked at entry, as the routine's error, the same as for
 * an {@code IN}.
 */
class InOutPlsIntegerTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_IN_OUT_INTS")
	interface Ints {
		void addPls(PlsqlOut<Integer> pValue);

		@PlsqlRoutine("ADD_PLS")
		void addPlsLong(PlsqlOut<Long> pValue);

		@PlsqlRoutine("ADD_PLS")
		void addPlsDecimal(PlsqlOut<BigDecimal> pValue);

		void addBinary(PlsqlOut<Integer> pValue);

		void addNatural(PlsqlOut<Integer> pValue);

		void addNaturaln(PlsqlOut<Integer> pValue);

		void addPositiven(PlsqlOut<Integer> pValue);

		void addSimple(PlsqlOut<Integer> pValue);

		void addRange(PlsqlOut<Integer> pValue);

		void addId(PlsqlOut<BigDecimal> pValue);

		String addAndName(String pName, PlsqlOut<Integer> pValue, PlsqlOut<Integer> pOut);
	}

	private static Ints ints() {
		return pkg(Ints.class);
	}

	private static <T> T added(java.util.function.Consumer<PlsqlOut<T>> call, T value) {
		PlsqlOut<T> out = value == null ? new PlsqlOut<>() : PlsqlOut.of(value);
		call.accept(out);
		return out.get();
	}

	@Test
	@DisplayName("a value goes in and comes back: PLS_INTEGER from an Integer, a Long and a BigDecimal, BINARY_INTEGER,"
			+ " and the subtypes within their constraints")
	void a_value_goes_in() {
		assertThat(added(ints()::addPls, 5)).isEqualTo(6);
		assertThat(added(ints()::addPlsLong, 5L)).isEqualTo(6L);
		assertThat(added(ints()::addPlsDecimal, BigDecimal.valueOf(5))).isEqualByComparingTo("6");
		assertThat(added(ints()::addPls, -2_147_483_647)).isEqualTo(-2_147_483_646);
		assertThat(added(ints()::addPls, 2_147_483_646)).isEqualTo(Integer.MAX_VALUE);
		assertThat(added(ints()::addBinary, 5)).isEqualTo(6);
		assertThat(added(ints()::addNatural, 0)).isEqualTo(1);
		assertThat(added(ints()::addNaturaln, 0)).isEqualTo(1);
		assertThat(added(ints()::addPositiven, 1)).isEqualTo(2);
		assertThat(added(ints()::addSimple, 5)).isEqualTo(6);
		assertThat(added(ints()::addRange, 9)).isEqualTo(10);
		assertThat(added(ints()::addId, BigDecimal.valueOf(5))).isEqualByComparingTo("6");
	}

	@Test
	@DisplayName("a null goes in where the type lets it, PLS_INTEGER, BINARY_INTEGER and NATURAL, and comes back null")
	void a_null_where_the_type_lets_it() {
		assertThat(added(ints()::addPls, null)).isNull();
		assertThat(added(ints()::addBinary, null)).isNull();
		assertThat(added(ints()::addNatural, null)).isNull();
	}

	@Test
	@DisplayName("a NOT NULL subtype refuses a null at entry, as the routine's error: NATURALN, POSITIVEN, SIMPLE_INTEGER"
			+ " and a subtype of NUMBER")
	void not_null_refused() {
		assertRaised(() -> added(ints()::addNaturaln, null), 6502);
		assertRaised(() -> added(ints()::addPositiven, null), 6502);
		assertRaised(() -> added(ints()::addSimple, null), 6502);
		assertRaised(() -> added(ints()::addId, null), 6502);
	}

	@Test
	@DisplayName("a range broken at entry is the routine's error: NATURAL, NATURALN, POSITIVEN and a subtype's RANGE;"
			+ " beyond PLS_INTEGER, ORA-01426")
	void range_refused() {
		assertRaised(() -> added(ints()::addNatural, -1), 6502);
		assertRaised(() -> added(ints()::addNaturaln, -1), 6502);
		assertRaised(() -> added(ints()::addPositiven, 0), 6502);
		assertRaised(() -> added(ints()::addRange, 11), 6502);
		assertRaised(() -> added(ints()::addPlsLong, 2_147_483_648L), 1426);
	}

	@Test
	@DisplayName("with a return value, an IN before and an OUT after: each in its place")
	void beside_other_arguments() {
		PlsqlOut<Integer> value = PlsqlOut.of(4);
		PlsqlOut<Integer> out = new PlsqlOut<>();
		assertThat(ints().addAndName("n", value, out)).isEqualTo("n=5");
		assertThat(value.get()).isEqualTo(5);
		assertThat(out.get()).isEqualTo(50);
		assertRaised(() -> ints().addAndName("n", new PlsqlOut<>(), new PlsqlOut<>()), 6502);
	}

	private static void assertRaised(Runnable call, int code) {
		assertThatThrownBy(call::run)
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(code));
	}
}
