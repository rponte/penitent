package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.HexFormat;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code %ROWTYPE} beside a table or a cursor of the same bare types and another precision, scale, length or length
 * semantics, which is read first (#429). Before 18c, as on Oracle 12.2, the dictionary does not name the argument's
 * table or cursor, and the library finds it by its shape (#350, #351); the driver passes the RECORD by position, in
 * the precision of the type it is bound as, so a lookalike would round a {@code NUMBER}, cut a second's fraction, pad
 * a {@code CHAR} or refuse a value the routine takes. The values go in and come out exactly, on every version.
 *
 * <p>Where the dictionary cannot tell two candidates apart before 19c, as two cursors of {@code FLOAT}s or of
 * expressions cast to {@code NUMBER}s of another scale, the argument is refused rather than bound as either.
 */
class RowtypeExactTypesTest extends OracleIntegrationTest {

	record Num(BigDecimal v) {
	}

	record Ts(LocalDateTime v) {
	}

	record Tz(OffsetDateTime v) {
	}

	record Ids(Duration v) {
	}

	record Iym(Period v) {
	}

	record Text(String v) {
	}

	record Bytes(byte[] v) {
	}

	record Sum(BigDecimal v, LocalDateTime w) {
	}

	record Cast(BigDecimal w) {
	}

	record Table(BigDecimal v, LocalDateTime t) {
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT")
	interface Exact {
		String inNum(Num p);

		void outNum(PlsqlOut<Num> p);

		String inTs(Ts p);

		void outTs(PlsqlOut<Ts> p);

		String inTz(Tz p);

		void outTz(PlsqlOut<Tz> p);

		String inLtz(Tz p);

		void outLtz(PlsqlOut<Tz> p);

		String inIds(Ids p);

		void outIds(PlsqlOut<Ids> p);

		String inIym(Iym p);

		void outIym(PlsqlOut<Iym> p);

		String inChr(Text p);

		void outChr(PlsqlOut<Text> p);

		String inVc(Text p);

		void outVc(PlsqlOut<Text> p);

		String inSem(Text p);

		void outSem(PlsqlOut<Text> p);

		String inRaw(Bytes p);

		void outRaw(PlsqlOut<Bytes> p);

		String inFlt(Num p);

		void outFlt(PlsqlOut<Num> p);

		String inSum(Sum p);

		void outSum(PlsqlOut<Sum> p);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT_TABLES")
	interface Tables {
		String inB(Table p);

		void outB(PlsqlOut<Table> p);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT_AMBIGUOUS")
	interface Ambiguous {
		String inFlt(Num p);

		void outFlt(PlsqlOut<Num> p);

		String inCast(Cast p);

		void outCast(PlsqlOut<Cast> p);
	}

	private static final LocalDateTime TS = LocalDateTime.parse("2026-01-02T03:04:05.123456");
	private static final OffsetDateTime TZ = OffsetDateTime.parse("2026-01-02T03:04:05.123456-03:00");
	private static final String ACCENTED = "áéíóú";
	private static final byte[] SIXTEEN = HexFormat.of().parseHex("00112233445566778899aabbccddeeff");

	private final Exact exact = pkg(Exact.class);

	@Test
	@DisplayName("a NUMBER(10,2) beside a NUMBER(10): 1.55 in and out, not refused nor rounded")
	void number_of_another_scale() {
		assertThat(exact.inNum(new Num(new BigDecimal("1.55")))).isEqualTo("1.55");
		assertThat(out(exact::outNum).v()).isEqualByComparingTo("1.55");
	}

	@Test
	@DisplayName("a TIMESTAMP(6) beside a TIMESTAMP(0): the fraction in and out")
	void timestamp_of_another_fraction() {
		assertThat(exact.inTs(new Ts(TS))).isEqualTo("2026-01-02 03:04:05.123456");
		assertThat(out(exact::outTs).v()).isEqualTo(TS);
	}

	@Test
	@DisplayName("a TIMESTAMP(6) WITH TIME ZONE beside a TIMESTAMP(0) WITH TIME ZONE: the fraction and the offset")
	void timestamp_with_time_zone_of_another_fraction() {
		assertThat(exact.inTz(new Tz(TZ))).isEqualTo("2026-01-02 03:04:05.123456 -03:00");
		assertThat(out(exact::outTz).v()).isEqualTo(TZ);
	}

	@Test
	@DisplayName("a TIMESTAMP(6) WITH LOCAL TIME ZONE beside a TIMESTAMP(0) WITH LOCAL TIME ZONE: the fraction")
	void timestamp_with_local_time_zone_of_another_fraction() {
		assertThat(exact.inLtz(new Tz(TZ))).isEqualTo("2026-01-02 06:04:05.123456");
		assertThat(out(exact::outLtz).v()).isAtSameInstantAs(TZ);
	}

	@Test
	@DisplayName("an INTERVAL DAY TO SECOND(6) beside a SECOND(0): the fraction in and out, not refused")
	void interval_day_to_second_of_another_fraction() {
		Duration duration = Duration.parse("P1DT2H3M4.123456S");
		assertThat(exact.inIds(new Ids(duration))).isEqualTo("+01 02:03:04.123456");
		assertThat(out(exact::outIds).v()).isEqualTo(duration);
	}

	@Test
	@DisplayName("an INTERVAL YEAR(4) TO MONTH beside a YEAR(2): 150 years in and out, not refused")
	void interval_year_to_month_of_another_precision() {
		assertThat(exact.inIym(new Iym(Period.of(150, 3, 0)))).isEqualTo("+0150-03");
		assertThat(out(exact::outIym).v()).isEqualTo(Period.of(150, 3, 0));
	}

	@Test
	@DisplayName("a CHAR(5) beside a CHAR(10): padded to 5 in and out")
	void char_of_another_length() {
		assertThat(exact.inChr(new Text("ab"))).isEqualTo("[ab   ]");
		assertThat(out(exact::outChr).v()).isEqualTo("ab   ");
	}

	@Test
	@DisplayName("a VARCHAR2(20) beside a VARCHAR2(2): ten characters in and out")
	void varchar2_of_another_length() {
		assertThat(exact.inVc(new Text("abcdefghij"))).isEqualTo("abcdefghij");
		assertThat(out(exact::outVc).v()).isEqualTo("abcdefghij");
	}

	@Test
	@DisplayName("a VARCHAR2(5 CHAR) beside a VARCHAR2(5 BYTE): five accented characters in and out")
	void varchar2_of_another_length_semantics() {
		assertThat(exact.inSem(new Text(ACCENTED))).isEqualTo(ACCENTED);
		assertThat(out(exact::outSem).v()).isEqualTo(ACCENTED);
	}

	@Test
	@DisplayName("a RAW(16) beside a RAW(2): sixteen bytes in and out")
	void raw_of_another_length() {
		assertThat(exact.inRaw(new Bytes(SIXTEEN))).isEqualTo("00112233445566778899AABBCCDDEEFF");
		assertThat(out(exact::outRaw).v()).isEqualTo(SIXTEEN);
	}

	@Test
	@DisplayName("a FLOAT, alone of its shape, whose precision the dictionary does not give before 19c")
	void float_alone_of_its_shape() {
		assertThat(exact.inFlt(new Num(new BigDecimal("1.23456789012345")))).isEqualTo("1.23456789012345");
		assertThat(out(exact::outFlt).v()).isEqualByComparingTo("1.23456789012345");
	}

	@Test
	@DisplayName("a cursor of expressions, alone of its shape, whose precision the dictionary does not keep")
	void expressions_alone_of_their_shape() {
		assertThat(exact.inSum(new Sum(new BigDecimal("12345.678"), TS))).isEqualTo("12345.678 2026-01-02 03:04:05.123456");
		Sum sum = out(exact::outSum);
		assertThat(sum.v()).isEqualByComparingTo("12345.678");
		assertThat(sum.w()).isEqualTo(TS);
	}

	@Test
	@DisplayName("validate takes every routine of the package")
	void validates() {
		PlsqlPackages.validate(exact);
	}

	@Test
	@DisplayName("a table's %ROWTYPE beside a table of the same columns of another scale and precision (#351)")
	void table_of_another_scale_and_precision() {
		Tables tables = pkg(Tables.class);
		assertThat(tables.inB(new Table(new BigDecimal("1.55"), TS))).isEqualTo("1.55 2026-01-02 03:04:05.123456");
		Table table = out(tables::outB);
		assertThat(table.v()).isEqualByComparingTo("1.55");
		assertThat(table.t()).isEqualTo(TS);
		PlsqlPackages.validate(tables);
	}

	@Test
	@DisplayName("from 18c, two cursors the dictionary of 12.2 cannot tell apart are bound by their names")
	void cursors_not_told_apart_by_12_2_from_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 18, "before 18c, the dictionary does not name the argument's cursor");
		Ambiguous ambiguous = pkg(Ambiguous.class);
		assertThat(ambiguous.inFlt(new Num(new BigDecimal("1.23456789012345")))).isEqualTo("1.23456789012345");
		assertThat(out(ambiguous::outFlt).v()).isEqualByComparingTo("1.23456789012345");
		assertThat(ambiguous.inCast(new Cast(new BigDecimal("1.55")))).isEqualTo("1.55");
		assertThat(out(ambiguous::outCast).w()).isEqualByComparingTo("1.55");
		PlsqlPackages.validate(ambiguous);
	}

	@Test
	@DisplayName("before 18c, two cursors the dictionary cannot tell apart are refused, at the call and in validate")
	void cursors_not_told_apart_refused_before_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, the dictionary names the argument's cursor");
		Ambiguous ambiguous = pkg(Ambiguous.class);
		assertThatThrownBy(() -> ambiguous.inFlt(new Num(BigDecimal.ONE))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> out(ambiguous::outFlt)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> ambiguous.inCast(new Cast(BigDecimal.ONE))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> out(ambiguous::outCast)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> PlsqlPackages.validate(ambiguous)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE")
				.hasMessageContaining("or it has several that the dictionary cannot tell apart");
	}

	private static <T> T out(Consumer<PlsqlOut<T>> call) {
		PlsqlOut<T> out = new PlsqlOut<>();
		call.accept(out);
		return out.get();
	}
}
