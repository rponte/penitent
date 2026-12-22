package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A whole {@code BINARY_DOUBLE} beyond 2⁵³, or {@code BINARY_FLOAT} beyond 2²⁴, read into an integer type, is the
 * value the type holds (#520): it was read through the shortest decimal of the double, so that 2⁶⁰,
 * {@code 1152921504606846976}, arrived as {@code 1152921504606847000}, without an error. On every path a value is read
 * on.
 */
class BinaryWholeReadTest extends OracleIntegrationTest {

	static final long TWO_60 = 1L << 60;

	static final long TWO_40 = 1L << 40;

	/** Beyond 2⁵³, and not a power of two: a double holds it, and its shortest decimal is not it. */
	static final long ODD_WHOLE = (1L << 53) + 2;

	record Longs(Long d, Long f) {
	}

	record Bigs(BigInteger d, BigInteger f) {
	}

	@PlsqlPackage("FIXTURE_BINARY_FLOATING")
	interface Floating {
		@PlsqlRoutine("ECHO_DOUBLE")
		Long echoDouble(Long p);

		@PlsqlRoutine("ECHO_DOUBLE")
		BigInteger echoDoubleBig(BigInteger p);

		@PlsqlRoutine("ECHO_DOUBLE")
		Double echoDoubleAsDouble(Long p);

		@PlsqlRoutine("ECHO_DOUBLE")
		Long echoDoubleFraction(Double p);

		@PlsqlRoutine("ECHO_FLOAT")
		Long echoFloat(Long p);

		@PlsqlRoutine("INOUT_DOUBLE")
		void inoutDouble(PlsqlOut<Long> p);

		@PlsqlRoutine("INOUT_FLOAT")
		void inoutFloat(PlsqlOut<Long> p);

		@PlsqlRoutine("ECHO_OBJ")
		Longs echoObj(Longs p);

		@PlsqlRoutine("ECHO_OBJ")
		Bigs echoObjBig(Bigs p);

		@PlsqlRoutine("ECHO_REC")
		Longs echoRec(Longs p);

		@PlsqlRoutine("ECHO_DOUBLES")
		List<Long> echoDoubles(List<Long> p);

		@PlsqlRoutine("ECHO_FLOATS")
		List<Long> echoFloats(List<Long> p);
	}

	@PlsqlPackage("FIXTURE_BINARY_WHOLE")
	interface Whole {
		void outDouble(PlsqlOut<Long> p);

		void outFloat(PlsqlOut<Long> p);

		List<Longs> rowsOf();
	}

	private final Floating floating = pkg(Floating.class);

	private final Whole whole = pkg(Whole.class);

	@Test
	@DisplayName("a return value and an IN OUT, read into a Long and a BigInteger")
	void parameters() {
		assertThat(floating.echoDouble(TWO_60)).isEqualTo(TWO_60);
		assertThat(floating.echoDouble(ODD_WHOLE)).isEqualTo(ODD_WHOLE);
		assertThat(floating.echoDouble(-TWO_60)).isEqualTo(-TWO_60);
		assertThat(floating.echoDoubleBig(BigInteger.TWO.pow(100))).isEqualTo(BigInteger.TWO.pow(100));
		assertThat(floating.echoFloat(TWO_40)).isEqualTo(TWO_40);
		assertThat(floating.echoFloat((1L << 24) + 2)).isEqualTo((1L << 24) + 2);

		PlsqlOut<Long> d = PlsqlOut.of(TWO_60);
		floating.inoutDouble(d);
		assertThat(d.get()).isEqualTo(TWO_60);
		PlsqlOut<Long> f = PlsqlOut.of(TWO_40);
		floating.inoutFloat(f);
		assertThat(f.get()).isEqualTo(TWO_40);
	}

	@Test
	@DisplayName("an OUT and a cursor's column")
	void out_and_cursor() {
		PlsqlOut<Long> d = new PlsqlOut<>();
		whole.outDouble(d);
		assertThat(d.get()).isEqualTo(TWO_60);
		PlsqlOut<Long> f = new PlsqlOut<>();
		whole.outFloat(f);
		assertThat(f.get()).isEqualTo(TWO_40);

		assertThat(whole.rowsOf()).containsExactly(new Longs(TWO_60, TWO_40));
	}

	@Test
	@DisplayName("an OBJECT's attribute, a RECORD's field and a collection's element")
	void composites() {
		assertThat(floating.echoObj(new Longs(TWO_60, TWO_40))).isEqualTo(new Longs(TWO_60, TWO_40));
		assertThat(floating.echoObjBig(new Bigs(BigInteger.TWO.pow(100), BigInteger.TWO.pow(40))))
				.isEqualTo(new Bigs(BigInteger.TWO.pow(100), BigInteger.TWO.pow(40)));
		assertThat(floating.echoRec(new Longs(ODD_WHOLE, TWO_40))).isEqualTo(new Longs(ODD_WHOLE, TWO_40));
		assertThat(floating.echoDoubles(List.of(TWO_60, ODD_WHOLE, -TWO_60))).containsExactly(TWO_60, ODD_WHOLE, -TWO_60);
		assertThat(floating.echoFloats(List.of(TWO_40))).containsExactly(TWO_40);
	}

	@Test
	@DisplayName("as before: a Double reads as the shortest decimal, and a fraction into a Long is refused")
	void unchanged() {
		assertThat(floating.echoDoubleAsDouble(TWO_60)).isEqualTo((double) TWO_60);
		assertThatThrownBy(() -> floating.echoDoubleFraction(2.5d)).isInstanceOf(PlsqlMappingException.class);
	}
}
