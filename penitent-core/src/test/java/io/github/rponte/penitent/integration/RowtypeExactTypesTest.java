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
 * <p>A cursor's column of an expression, or of a table's {@code INTEGER}, holds any number in the cursor's
 * {@code %ROWTYPE}, as the dictionary says, giving no precision: two such cursors bind alike. A cursor's
 * {@code FLOAT}, whose precision {@code ALL_PLSQL_TYPE_ATTRS} does not give before 19c, is refused there: bound as one
 * of another precision, it would lose digits without an error.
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

		String inSum(Sum p);

		void outSum(PlsqlOut<Sum> p);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT_TABLES")
	interface Tables {
		String inB(Table p);

		void outB(PlsqlOut<Table> p);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT_FLOAT")
	interface Floats {
		String inFlt(Num p);

		void outFlt(PlsqlOut<Num> p);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_EXACT_CASTS")
	interface Casts {
		String inFlt(Cast p);

		void outFlt(PlsqlOut<Cast> p);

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
		cursorsListed();
		assertThat(exact.inNum(new Num(new BigDecimal("1.55")))).isEqualTo("1.55");
		assertThat(out(exact::outNum).v()).isEqualByComparingTo("1.55");
	}

	@Test
	@DisplayName("a TIMESTAMP(6) beside a TIMESTAMP(0): the fraction in and out")
	void timestamp_of_another_fraction() {
		cursorsListed();
		assertThat(exact.inTs(new Ts(TS))).isEqualTo("2026-01-02 03:04:05.123456");
		assertThat(out(exact::outTs).v()).isEqualTo(TS);
	}

	@Test
	@DisplayName("a TIMESTAMP(6) WITH TIME ZONE beside a TIMESTAMP(0) WITH TIME ZONE: the fraction and the offset")
	void timestamp_with_time_zone_of_another_fraction() {
		cursorsListed();
		assertThat(exact.inTz(new Tz(TZ))).isEqualTo("2026-01-02 03:04:05.123456 -03:00");
		assertThat(out(exact::outTz).v()).isEqualTo(TZ);
	}

	@Test
	@DisplayName("a TIMESTAMP(6) WITH LOCAL TIME ZONE beside a TIMESTAMP(0) WITH LOCAL TIME ZONE: the fraction")
	void timestamp_with_local_time_zone_of_another_fraction() {
		cursorsListed();
		assertThat(exact.inLtz(new Tz(TZ))).isEqualTo("2026-01-02 06:04:05.123456");
		assertThat(out(exact::outLtz).v()).isAtSameInstantAs(TZ);
	}

	@Test
	@DisplayName("an INTERVAL DAY TO SECOND(6) beside a SECOND(0): the fraction in and out, not refused")
	void interval_day_to_second_of_another_fraction() {
		cursorsListed();
		Duration duration = Duration.parse("P1DT2H3M4.123456S");
		assertThat(exact.inIds(new Ids(duration))).isEqualTo("+01 02:03:04.123456");
		assertThat(out(exact::outIds).v()).isEqualTo(duration);
	}

	@Test
	@DisplayName("an INTERVAL YEAR(4) TO MONTH beside a YEAR(2): 150 years in and out, not refused")
	void interval_year_to_month_of_another_precision() {
		cursorsListed();
		assertThat(exact.inIym(new Iym(Period.of(150, 3, 0)))).isEqualTo("+0150-03");
		assertThat(out(exact::outIym).v()).isEqualTo(Period.of(150, 3, 0));
	}

	@Test
	@DisplayName("a CHAR(5) beside a CHAR(10): padded to 5 in and out")
	void char_of_another_length() {
		cursorsListed();
		assertThat(exact.inChr(new Text("ab"))).isEqualTo("[ab   ]");
		assertThat(out(exact::outChr).v()).isEqualTo("ab   ");
	}

	@Test
	@DisplayName("a VARCHAR2(20) beside a VARCHAR2(2): ten characters in and out")
	void varchar2_of_another_length() {
		cursorsListed();
		assertThat(exact.inVc(new Text("abcdefghij"))).isEqualTo("abcdefghij");
		assertThat(out(exact::outVc).v()).isEqualTo("abcdefghij");
	}

	@Test
	@DisplayName("a VARCHAR2(5 CHAR) beside a VARCHAR2(5 BYTE): five accented characters in and out")
	void varchar2_of_another_length_semantics() {
		cursorsListed();
		assertThat(exact.inSem(new Text(ACCENTED))).isEqualTo(ACCENTED);
		assertThat(out(exact::outSem).v()).isEqualTo(ACCENTED);
	}

	@Test
	@DisplayName("a RAW(16) beside a RAW(2): sixteen bytes in and out")
	void raw_of_another_length() {
		cursorsListed();
		assertThat(exact.inRaw(new Bytes(SIXTEEN))).isEqualTo("00112233445566778899AABBCCDDEEFF");
		assertThat(out(exact::outRaw).v()).isEqualTo(SIXTEEN);
	}

	@Test
	@DisplayName("a cursor of expressions, which hold any number, as the dictionary says")
	void expressions_alone_of_their_shape() {
		cursorsListed();
		assertThat(exact.inSum(new Sum(new BigDecimal("12345.678"), TS))).isEqualTo("12345.678 2026-01-02 03:04:05.123456");
		Sum sum = out(exact::outSum);
		assertThat(sum.v()).isEqualByComparingTo("12345.678");
		assertThat(sum.w()).isEqualTo(TS);
	}

	@Test
	@DisplayName("validate takes every routine of the package")
	void validates() {
		cursorsListed();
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
	@DisplayName("cursors of expressions cast to other precisions and scales, which hold any number, bind alike")
	void cursors_of_casts_bind_alike() {
		cursorsListed();
		Casts casts = pkg(Casts.class);
		assertThat(casts.inFlt(new Cast(new BigDecimal("1.23456789012345")))).isEqualTo("1.23456789012345");
		assertThat(out(casts::outFlt).w()).isEqualByComparingTo("1.23456789012345");
		assertThat(casts.inCast(new Cast(new BigDecimal("1.55")))).isEqualTo("1.55");
		assertThat(out(casts::outCast).w()).isEqualByComparingTo("1.55");
		PlsqlPackages.validate(casts);
	}

	@Test
	@DisplayName("from 18c, a cursor's FLOAT, which the dictionary names there, in and out")
	void float_of_a_cursor_from_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 18, "before 18c, the dictionary does not name the argument's cursor");
		Floats floats = pkg(Floats.class);
		assertThat(floats.inFlt(new Num(new BigDecimal("1.23456789012345")))).isEqualTo("1.23456789012345");
		assertThat(out(floats::outFlt).v()).isEqualByComparingTo("1.23456789012345");
		PlsqlPackages.validate(floats);
	}

	@Test
	@DisplayName("before 18c, a cursor's FLOAT, whose precision the dictionary does not give, is refused, at the call"
			+ " and in validate")
	void float_of_a_cursor_refused_before_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, the dictionary names the argument's cursor");
		Floats floats = pkg(Floats.class);
		assertThatThrownBy(() -> floats.inFlt(new Num(BigDecimal.ONE))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> out(floats::outFlt)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE");
		assertThatThrownBy(() -> PlsqlPackages.validate(floats)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is a %ROWTYPE")
				.hasMessageContaining(DATABASE_MAJOR_VERSION >= 12 ? "whose precision the dictionary does not give"
						: "nor which cursors a package has");
	}

	/**
	 * Only a cursor of the package fits these arguments, and Oracle 11.2's dictionary lists no package's cursors: they
	 * are refused there (#451, #685), as {@code RowtypeArgumentsTest} proves, until #687.
	 */
	private static void cursorsListed() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 lists no package's cursors: a cursor's %ROWTYPE is"
				+ " refused there (#685)");
	}

	private static <T> T out(Consumer<PlsqlOut<T>> call) {
		PlsqlOut<T> out = new PlsqlOut<>();
		call.accept(out);
		return out.get();
	}
}
