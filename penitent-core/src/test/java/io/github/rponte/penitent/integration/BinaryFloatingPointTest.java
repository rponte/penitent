package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A value sent to a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} goes as the {@code double} or the {@code float}
 * the type holds, exactly, on every path, or is refused before the call (#508). Before, a value the type does not
 * hold arrived as another, silently, as a parameter, and an attribute or an element of any other Java type than the
 * type's own failed in the driver, {@code 42} included.
 */
class BinaryFloatingPointTest extends OracleIntegrationTest {

	static final long BEYOND_DOUBLE = (1L << 53) + 1;

	static final int BEYOND_FLOAT = (1 << 24) + 1;

	record Longs(Long d, Long f) {
	}

	record Decimals(BigDecimal d, BigDecimal f) {
	}

	record Doubles(Double d, Double f) {
	}

	record Floats(Float d, Float f) {
	}

	record Integers(Integer d, Integer f) {
	}

	record Texts(String d, String f) {
	}

	record Flags(Boolean d, Boolean f) {
	}

	record LongLists(List<Long> ds, List<Long> fs) {
	}

	record DecimalLists(List<BigDecimal> ds, List<BigDecimal> fs) {
	}

	@PlsqlPackage("FIXTURE_BINARY_FLOATING")
	interface Binary {
		int calls();

		@PlsqlRoutine("ECHO_DOUBLE")
		Long longToDouble(Long p);

		@PlsqlRoutine("ECHO_DOUBLE")
		Double longAsDouble(Long p);

		@PlsqlRoutine("ECHO_DOUBLE")
		BigDecimal decimalToDouble(BigDecimal p);

		@PlsqlRoutine("ECHO_DOUBLE")
		BigDecimal bigIntegerToDouble(BigInteger p);

		@PlsqlRoutine("ECHO_DOUBLE")
		Double textToDouble(String p);

		@PlsqlRoutine("ECHO_FLOAT")
		Long longToFloat(Long p);

		@PlsqlRoutine("ECHO_FLOAT")
		Integer integerToFloat(Integer p);

		@PlsqlRoutine("ECHO_FLOAT")
		Float decimalToFloat(BigDecimal p);

		@PlsqlRoutine("ECHO_FLOAT")
		Float doubleToFloat(Double p);

		@PlsqlRoutine("SEEN_DOUBLE")
		String seenLong(Long p);

		@PlsqlRoutine("INOUT_DOUBLE")
		void longInOutDouble(PlsqlOut<Long> p);

		@PlsqlRoutine("INOUT_FLOAT")
		void decimalInOutFloat(PlsqlOut<BigDecimal> p);

		@PlsqlRoutine("ECHO_OBJ")
		Longs longs(Longs p);

		@PlsqlRoutine("ECHO_OBJ")
		Decimals decimals(Decimals p);

		@PlsqlRoutine("ECHO_OBJ")
		Doubles doubles(Doubles p);

		@PlsqlRoutine("ECHO_OBJ")
		Floats floats(Floats p);

		@PlsqlRoutine("ECHO_OBJ")
		Integers integers(Integers p);

		@PlsqlRoutine("ECHO_OBJ")
		Texts texts(Texts p);

		@PlsqlRoutine("ECHO_OBJ")
		Flags flags(Flags p);

		@PlsqlRoutine("ECHO_REC")
		Longs longFields(Longs p);

		@PlsqlRoutine("ECHO_REC")
		Decimals decimalFields(Decimals p);

		@PlsqlRoutine("ECHO_DOUBLES")
		List<Long> longElements(List<Long> p);

		@PlsqlRoutine("ECHO_DOUBLES")
		List<Float> floatElements(List<Float> p);

		@PlsqlRoutine("ECHO_DOUBLES")
		List<Boolean> flagElements(List<Boolean> p);

		@PlsqlRoutine("ECHO_FLOATS")
		List<BigDecimal> decimalFloatElements(List<BigDecimal> p);

		@PlsqlRoutine("ECHO_FLOATS")
		List<Double> doubleFloatElements(List<Double> p);

		@PlsqlRoutine("ECHO_LISTS")
		LongLists longLists(LongLists p);

		@PlsqlRoutine("ECHO_LISTS")
		DecimalLists decimalLists(DecimalLists p);
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := FIXTURE_BINARY_FLOATING.echo_obj(:o); end;", resultType = "BINF_OBJ")
		Longs longs(@PlsqlType("BINF_OBJ") Longs o);
	}

	private final Binary binary = pkg(Binary.class);

	@Test
	@DisplayName("a parameter takes a value the type holds, of any numeric type, as that value")
	void parameters_take_what_the_type_holds() {
		assertThat(binary.longToDouble(1L << 53)).isEqualTo(1L << 53);
		// read back into a Long as the value the type holds, not its shortest decimal's digits (#520)
		assertThat(binary.longToDouble(1L << 60)).isEqualTo(1L << 60);
		assertThat(binary.longAsDouble(1L << 60)).isEqualTo((double) (1L << 60));
		assertThat(binary.decimalToDouble(new BigDecimal("0.1"))).isEqualByComparingTo("0.1");
		assertThat(binary.bigIntegerToDouble(BigInteger.valueOf(42))).isEqualByComparingTo("42");
		assertThat(binary.textToDouble("2.5")).isEqualTo(2.5d);
		assertThat(binary.seenLong(1L << 53)).isEqualTo("9007199254740992");
		assertThat(binary.longToFloat(1L << 24)).isEqualTo(1L << 24);
		assertThat(binary.integerToFloat(-(1 << 24))).isEqualTo(-(1 << 24));
		assertThat(binary.decimalToFloat(new BigDecimal("0.1"))).isEqualTo(0.1f);
		assertThat(binary.doubleToFloat(0.1d)).isEqualTo(0.1f);
		assertThat(binary.doubleToFloat(Double.NaN)).isNaN();

		PlsqlOut<Long> whole = PlsqlOut.of(1L << 53);
		binary.longInOutDouble(whole);
		assertThat(whole.get()).isEqualTo(1L << 53);
		PlsqlOut<BigDecimal> decimal = PlsqlOut.of(new BigDecimal("2.5"));
		binary.decimalInOutFloat(decimal);
		assertThat(decimal.get()).isEqualByComparingTo("2.5");
	}

	@Test
	@DisplayName("an attribute and a field take any numeric type, as a parameter does, where they failed in the driver")
	void attributes_take_what_a_parameter_takes() {
		assertThat(binary.longs(new Longs(1L << 53, 42L))).isEqualTo(new Longs(1L << 53, 42L));
		assertThat(binary.decimals(new Decimals(new BigDecimal("0.1"), new BigDecimal("2.5"))))
				.satisfies(back -> {
					assertThat(back.d()).isEqualByComparingTo("0.1");
					assertThat(back.f()).isEqualByComparingTo("2.5");
				});
		assertThat(binary.doubles(new Doubles(0.1d, 0.1d)).d()).isEqualTo(0.1d);
		assertThat(binary.floats(new Floats(0.5f, 0.1f))).isEqualTo(new Floats(0.5f, 0.1f));
		assertThat(binary.integers(new Integers(42, -7))).isEqualTo(new Integers(42, -7));
		assertThat(binary.texts(new Texts("42", "2.5")).f()).isEqualTo("2.5");
		assertThat(binary.flags(new Flags(true, false))).isEqualTo(new Flags(true, false));
		assertThat(binary.longFields(new Longs(1L << 53, 42L))).isEqualTo(new Longs(1L << 53, 42L));
		assertThat(binary.longFields(new Longs(null, 42L))).isEqualTo(new Longs(null, 42L));
		assertThat(binary.decimalFields(new Decimals(new BigDecimal("0.1"), BigDecimal.ONE)).d())
				.isEqualByComparingTo("0.1");
		assertThat(pkg(Blocks.class).longs(new Longs(7L, 8L))).isEqualTo(new Longs(7L, 8L));
	}

	@Test
	@DisplayName("an element, of a parameter or of an attribute, takes any numeric type, where it failed in the driver")
	void elements_take_what_a_parameter_takes() {
		assertThat(binary.longElements(List.of(1L << 53, 42L))).containsExactly(1L << 53, 42L);
		assertThat(binary.floatElements(List.of(0.5f, 0.1f))).containsExactly(0.5f, (float) (double) 0.1f);
		assertThat(binary.flagElements(List.of(true, false))).containsExactly(true, false);
		assertThat(binary.decimalFloatElements(List.of(new BigDecimal("0.1"), BigDecimal.TEN)))
				.usingElementComparator(BigDecimal::compareTo)
				.containsExactly(new BigDecimal("0.1"), BigDecimal.TEN);
		assertThat(binary.doubleFloatElements(List.of(0.5d, 0.1d)).get(0)).isEqualTo(0.5d);
		assertThat(binary.longLists(new LongLists(List.of(1L << 53), List.of(1L << 24))))
				.isEqualTo(new LongLists(List.of(1L << 53), List.of(1L << 24)));
		assertThat(binary.decimalLists(new DecimalLists(List.of(new BigDecimal("0.1")), List.of(BigDecimal.ONE)))
				.ds().get(0)).isEqualByComparingTo("0.1");
	}

	@Test
	@DisplayName("a value the type does not hold is refused before the call, on every path, naming what it would be")
	void what_the_type_does_not_hold_is_refused() {
		refusedBefore(() -> binary.longToDouble(BEYOND_DOUBLE), "P of", "is a BINARY_DOUBLE",
				"does not hold 9007199254740993 and would get 9007199254740992 instead");
		refusedBefore(() -> binary.decimalToDouble(new BigDecimal("12345678901234567.89")),
				"does not hold 12345678901234567.89 and would get 12345678901234568 instead");
		refusedBefore(() -> binary.bigIntegerToDouble(BigInteger.valueOf(BEYOND_DOUBLE)), "9007199254740993");
		refusedBefore(() -> binary.textToDouble("9007199254740993"), "9007199254740993");
		refusedBefore(() -> binary.longToFloat((long) BEYOND_FLOAT), "is a BINARY_FLOAT", "16777217");
		refusedBefore(() -> binary.integerToFloat(BEYOND_FLOAT), "16777217");
		refusedBefore(() -> binary.decimalToFloat(new BigDecimal("1.23456789")), "would get 1.2345679 instead");
		refusedBefore(() -> binary.doubleToFloat(1e300), "would get Infinity instead");
		refusedBefore(() -> binary.longInOutDouble(PlsqlOut.of(BEYOND_DOUBLE)), "9007199254740993");
		refusedBefore(() -> binary.decimalInOutFloat(PlsqlOut.of(new BigDecimal("1.23456789"))), "1.23456789");

		refusedBefore(() -> binary.longs(new Longs(BEYOND_DOUBLE, 1L)), "D of", "BINF_OBJ", "9007199254740993");
		refusedBefore(() -> binary.longs(new Longs(1L, (long) BEYOND_FLOAT)), "F of", "BINF_OBJ", "16777217");
		refusedBefore(() -> binary.doubles(new Doubles(1d, 1e300)), "F of", "BINF_OBJ", "Infinity");
		refusedBefore(() -> binary.longFields(new Longs(BEYOND_DOUBLE, 1L)), "9007199254740993");
		refusedBefore(() -> binary.longElements(List.of(1L, BEYOND_DOUBLE)), "9007199254740993");
		refusedBefore(() -> binary.decimalFloatElements(List.of(new BigDecimal("1.23456789"))), "1.23456789");
		refusedBefore(() -> binary.doubleFloatElements(List.of(1.23456789d)), "1.23456789");
		refusedBefore(() -> binary.longLists(new LongLists(List.of(), List.of((long) BEYOND_FLOAT))), "16777217");
		refusedBefore(() -> pkg(Blocks.class).longs(new Longs(BEYOND_DOUBLE, 1L)), "9007199254740993");
	}

	/** Refused before the call, the routine not run, the message naming each of {@code parts}. */
	private void refusedBefore(ThrowingCallable call, String... parts) {
		int before = binary.calls();
		assertThatThrownBy(call).isInstanceOf(PlsqlMappingException.class).hasMessageContainingAll(parts);
		assertThat(binary.calls()).as("the routine's calls").isEqualTo(before);
	}
}
