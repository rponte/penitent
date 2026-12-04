package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Period;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@link Duration} or a {@link Period} sent to an {@code INTERVAL}, by the target's precision from the dictionary
 * (#203), in every path: what the type holds sent, a {@code Period} of 12 months or more as Oracle reads the text
 * {@code P14M}, a year and two months; refused before the call, what Oracle rounded, stored corrupt, refused as the
 * routine's error, failed with an internal error, or closed the connection over. The fixture is
 * {@link IntervalTextTest}'s.
 */
class IntervalValuesTest extends OracleIntegrationTest {

	@PlsqlPackage("ITX_PKG")
	interface Intervals {
		String ds(Duration p);

		String ds59(Duration p);

		String ym(Period p);

		String ym4(Period p);

		void dsInout(PlsqlOut<Duration> p);

		void ymInout(PlsqlOut<Period> p);
	}

	record Itx(Duration a, Duration b, Period c, Period d) {
	}

	record Rec(Duration a, Period c) {
	}

	@PlsqlPackage("ITX_PKG")
	interface Composites {
		String obj(Itx p);

		String recOf(Rec p);

		String dsList(List<Duration> p);

		String ymList(List<Period> p);
	}

	@BeforeAll
	static void create() {
		IntervalTextTest.create();
		IntervalTextTest.requireCompiled();
	}

	@AfterAll
	static void drop() {
		IntervalTextTest.drop();
	}

	private final Intervals intervals = PlsqlPackages.create(Intervals.class, DATA_SOURCE);
	private final Composites composites = PlsqlPackages.create(Composites.class, DATA_SOURCE);

	private static String outcome(Supplier<String> call) {
		try {
			return call.get();
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage();
		} catch (RuntimeException e) {
			return "! " + e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	// --- what the type holds, sent as it is -------------------------------------------------------------------------

	@Test
	@DisplayName("a Duration within the type's precision, at its edges, sent as it is")
	void duration_within() {
		assertThat(intervals.ds(Duration.ofSeconds(1, 123_456_000))).isEqualTo("+00 00:00:01.123456");
		assertThat(intervals.ds(Duration.ofSeconds(1, 120_000_000))).isEqualTo("+00 00:00:01.120000");
		assertThat(intervals.ds(Duration.ofDays(99).plusHours(23).plusMinutes(59).plusSeconds(59).plusNanos(999_999_000)))
				.isEqualTo("+99 23:59:59.999999");
		assertThat(intervals.ds(Duration.ofDays(-99))).isEqualTo("-99 00:00:00.000000");
		assertThat(intervals.ds(Duration.ZERO)).isEqualTo("+00 00:00:00.000000");
		assertThat(intervals.ds59(Duration.ofDays(99_999).plusNanos(123_456_789)))
				.isEqualTo("+99999 00:00:00.123456789");
	}

	@Test
	@DisplayName("a Period within the type's precision sent; 12 months or more as a year and the months left, as Oracle reads P14M")
	void period_within() {
		assertThat(intervals.ym(Period.of(1, 2, 0))).isEqualTo("+01-02");
		assertThat(intervals.ym(Period.ofMonths(14))).isEqualTo("+01-02");
		assertThat(intervals.ym(Period.of(1, 14, 0))).isEqualTo("+02-02");
		assertThat(intervals.ym(Period.ofMonths(-14))).isEqualTo("-01-02");
		assertThat(intervals.ym(Period.of(1, -2, 0))).isEqualTo("+00-10");
		assertThat(intervals.ym(Period.ofMonths(1188))).isEqualTo("+99-00");
		assertThat(intervals.ym(Period.of(99, 11, 0))).isEqualTo("+99-11");
		assertThat(intervals.ym4(Period.of(9999, 11, 0))).isEqualTo("+9999-11");
	}

	@Test
	@DisplayName("an IN OUT Duration and Period: sent by the same rules, read back")
	void in_out() {
		PlsqlOut<Duration> duration = PlsqlOut.of(Duration.ofSeconds(1, 500_000_000));
		intervals.dsInout(duration);
		assertThat(duration.get()).isEqualTo(Duration.ofSeconds(2, 500_000_000));

		PlsqlOut<Period> period = PlsqlOut.of(Period.ofMonths(13));
		intervals.ymInout(period);
		assertThat(period.get()).isEqualTo(Period.of(1, 2, 0));

		assertThat(outcome(() -> {
			intervals.dsInout(PlsqlOut.of(Duration.ofDays(100)));
			return "sent";
		})).startsWith("refused: dsInout(PlsqlOut): P of PENITENT_IT_CORE.ITX_PKG.DS_INOUT is an INTERVAL DAY(2) TO SECOND(6)")
				.contains("up to 99 days");
	}

	// --- refused: rounded, stored corrupt, or failing as the routine's error ----------------------------------------

	@Test
	@DisplayName("a Duration with more digits of a fraction than the type keeps: refused, rather than rounded")
	void duration_fraction_beyond() {
		assertThat(outcome(() -> intervals.ds(Duration.ofNanos(123_456_789))))
				.startsWith("refused: ds(Duration): P of PENITENT_IT_CORE.ITX_PKG.DS is an INTERVAL DAY(2) TO SECOND(6), and the"
						+ " Duration PT0.123456789S has 9 digits of a second's fraction, which Oracle would round, silently:"
						+ " send at most 6");
		assertThat(outcome(() -> intervals.ds(Duration.ofNanos(1_234_567_00L)))).contains("has 7 digits");
		assertThat(outcome(() -> intervals.ds(Duration.ofNanos(1)))).contains("has 9 digits");
	}

	@Test
	@DisplayName("a Duration or a Period beyond the leading precision: refused, rather than the routine's error")
	void beyond_the_leading_precision() {
		assertThat(outcome(() -> intervals.ds(Duration.ofDays(100))))
				.startsWith("refused: ds(Duration): P of PENITENT_IT_CORE.ITX_PKG.DS is an INTERVAL DAY(2) TO SECOND(6), and the"
						+ " Duration PT2400H is 100 days, more than it holds, up to 99 days");
		assertThat(outcome(() -> intervals.ds(Duration.ofDays(-100)))).contains("up to 99 days");
		assertThat(outcome(() -> intervals.ds59(Duration.ofDays(100_000)))).contains("up to 99999 days");
		assertThat(outcome(() -> intervals.ym(Period.ofYears(100))))
				.startsWith("refused: ym(Period): P of PENITENT_IT_CORE.ITX_PKG.YM is an INTERVAL YEAR(2) TO MONTH, and the"
						+ " Period P100Y is 100 years, more than it holds, up to 99 years");
		assertThat(outcome(() -> intervals.ym(Period.ofMonths(1200)))).contains("is 100 years");
		assertThat(outcome(() -> intervals.ym4(Period.ofYears(10_000)))).contains("up to 9999 years");
	}

	@Test
	@DisplayName("a Period with days: refused, as before, naming where")
	void period_with_days() {
		assertThat(outcome(() -> intervals.ym(Period.of(1, 2, 3))))
				.startsWith("refused: ym(Period): P of PENITENT_IT_CORE.ITX_PKG.YM is an INTERVAL YEAR(2) TO MONTH, and the"
						+ " Period P1Y2M3D has days, which an INTERVAL YEAR TO MONTH does not hold");
	}

	// --- every path: an attribute, a field, an element, where Oracle failed worse ----------------------------------

	@Test
	@DisplayName("an OBJECT's attributes, each by its own precision, where Oracle failed with ORA-00600")
	void object_attributes() {
		assertThat(composites.obj(new Itx(Duration.ofHours(26), Duration.ofDays(99_999).plusNanos(123_456_789),
				Period.ofMonths(14), Period.ofYears(9999)))).isEqualTo(
						"+01 02:00:00.000000|+99999 00:00:00.123456789|+01-02|+9999-00");
		assertThat(outcome(() -> composites.obj(new Itx(Duration.ofDays(100), null, null, null))))
				.startsWith("refused: obj(Itx): A of PENITENT_IT_CORE.ITX_T is an INTERVAL DAY(2) TO SECOND(6), and the"
						+ " Duration PT2400H is 100 days");
		assertThat(outcome(() -> composites.obj(new Itx(Duration.ofNanos(1_234_567_00L), null, null, null))))
				.contains("has 7 digits");
		assertThat(outcome(() -> composites.obj(new Itx(null, null, Period.ofYears(100), null))))
				.startsWith("refused: obj(Itx): C of PENITENT_IT_CORE.ITX_T is an INTERVAL YEAR(2) TO MONTH, and the Period"
						+ " P100Y is 100 years");
	}

	@Test
	@DisplayName("a RECORD's fields")
	void record_fields() {
		assertThat(composites.recOf(new Rec(Duration.ofMillis(-500), Period.ofMonths(-14))))
				.isEqualTo("-00 00:00:00.500000|-01-02");
		assertThat(outcome(() -> composites.recOf(new Rec(Duration.ofDays(100), null))))
				.startsWith("refused: recOf(Rec): A of PENITENT_IT_CORE.ITX_PKG.REC is an INTERVAL DAY(2) TO SECOND(6)");
	}

	@Test
	@DisplayName("a collection's elements, by the element type's precision, where Oracle closed the connection")
	void collection_elements() {
		assertThat(composites.dsList(List.of(Duration.ofDays(999).plusMillis(120)))).isEqualTo("+999 00:00:00.12");
		assertThat(composites.ymList(List.of(Period.ofMonths(14)))).isEqualTo("+01-02");
		assertThat(outcome(() -> composites.dsList(List.of(Duration.ofMillis(123)))))
				.startsWith("refused: dsList(List): an element of PENITENT_IT_CORE.ITX_DS_LIST is an INTERVAL DAY(3) TO"
						+ " SECOND(2), and the Duration PT0.123S has 3 digits");
		assertThat(outcome(() -> composites.dsList(List.of(Duration.ofDays(1000))))).contains("up to 999 days");
		assertThat(outcome(() -> composites.ymList(List.of(Period.ofYears(100))))).contains("up to 99 years");
	}
}
