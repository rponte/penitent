package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * An object type is matched by value attribute by attribute, for each scalar type an attribute can have (#259): dates
 * with their time, fractions of a second, time zones, LOBs, binaries, intervals, binary floating point, fixed-length
 * and national text, and BOOLEAN where Oracle 23ai has it. Each test stubs one object, calls the routine with it,
 * finds no stub for each of the others, which differ from it in one attribute, a NULL one included, and verifies all
 * of them by value. Two values the database holds as equal match, as the same instant at another offset.
 */
class MatchCompositeAttributesTest {

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesEvent(Event pEvent);

		BigDecimal takesStamp(Stamp pStamp);

		BigDecimal takesPayload(Payload pPayload);

		BigDecimal takesMeasure(Measure pMeasure);

		BigDecimal takesNames(List<String> pNames);
	}

	@PlsqlPackage("FREIGHT_FLAG_ARGS")
	interface FlagArgs {
		BigDecimal takesFlag(Flag pFlag);
	}

	/** FREIGHT_EVENT_T: a DATE and a TIMESTAMP. */
	record Event(Long id, LocalDateTime happened, LocalDateTime stampedAt) {
	}

	/** FREIGHT_STAMP_T: a TIMESTAMP WITH TIME ZONE and one WITH LOCAL TIME ZONE. */
	record Stamp(Long id, OffsetDateTime departsAt, Instant loggedAt) {
	}

	/** FREIGHT_PAYLOAD_T: a RAW, a CLOB and a BLOB. */
	record Payload(Long id, byte[] digest, String doc, byte[] image) {
	}

	/** FREIGHT_MEASURE_T. */
	record Measure(Long id, BigDecimal amount, Duration days, Period months, Double weight, Float ratio, String code,
			String name, String note) {
	}

	/** FREIGHT_FLAG_T: a BOOLEAN, which only Oracle 23ai has in an object type. */
	record Flag(Long id, Boolean active) {
	}

	private static final LocalDateTime HAPPENED = LocalDateTime.of(2017, 4, 5, 10, 20, 30);
	private static final LocalDateTime STAMPED_AT = LocalDateTime.of(2017, 4, 5, 10, 20, 30, 123_456_000);
	private static final OffsetDateTime DEPARTS_AT = OffsetDateTime.of(2017, 4, 5, 10, 20, 30, 0, ZoneOffset.UTC);
	private static final Instant LOGGED_AT = Instant.parse("2017-04-05T10:20:30.123456Z");

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(Args.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/**
	 * Stubs {@code value}, calls with it and with each of {@code others}, which no stub matches, and verifies each by
	 * value: once for each, and never for an object nobody sent.
	 */
	@SafeVarargs
	private <M, T> void matches(Class<M> type, M real, BiFunction<M, T, BigDecimal> routine, T value, T... others) {
		M mock = mocks.mock(type);
		when(routine.apply(mock, value)).thenReturn(BigDecimal.ONE);

		assertThat(routine.apply(real, value)).isEqualByComparingTo("1");
		for (T other : others) {
			assertThatThrownBy(() -> routine.apply(real, other)).isInstanceOfSatisfying(
					PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		routine.apply(verify(mock), value);
		for (T other : others) {
			routine.apply(verify(mock), other);
		}
	}

	@Test
	@DisplayName("a DATE by its time to the second, and a TIMESTAMP by its fraction")
	void dates() {
		matches(Args.class, args, Args::takesEvent, new Event(1L, HAPPENED, STAMPED_AT),
				new Event(1L, HAPPENED.plusSeconds(1), STAMPED_AT),
				new Event(1L, HAPPENED, STAMPED_AT.plusNanos(1_000)),
				new Event(1L, null, STAMPED_AT),
				new Event(1L, HAPPENED, null));
	}

	@Test
	@DisplayName("a TIMESTAMP WITH TIME ZONE and one WITH LOCAL TIME ZONE by the instant they are")
	void time_zones() {
		matches(Args.class, args, Args::takesStamp, new Stamp(1L, DEPARTS_AT, LOGGED_AT),
				new Stamp(1L, DEPARTS_AT.plusSeconds(1), LOGGED_AT),
				new Stamp(1L, DEPARTS_AT, LOGGED_AT.plusNanos(1_000)),
				new Stamp(1L, null, LOGGED_AT),
				new Stamp(1L, DEPARTS_AT, null));
	}

	@Test
	@DisplayName("the same instant at another offset matches, as the database compares it")
	void same_instant_at_another_offset() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesStamp(new Stamp(1L, DEPARTS_AT, LOGGED_AT))).thenReturn(BigDecimal.ONE);

		Stamp elsewhere = new Stamp(1L, DEPARTS_AT.withOffsetSameInstant(ZoneOffset.ofHours(-3)), LOGGED_AT);
		assertThat(args.takesStamp(elsewhere)).isEqualByComparingTo("1");
		verify(mock).takesStamp(new Stamp(1L, DEPARTS_AT, LOGGED_AT));
		verify(mock).takesStamp(elsewhere);
	}

	@Test
	@DisplayName("a RAW, a CLOB and a BLOB by their content, to the last byte and character")
	void lobs_and_binaries() {
		byte[] digest = { 1, 2, 3, (byte) 0xFF };
		byte[] image = { 9, 8, 7, 0 };
		matches(Args.class, args, Args::takesPayload, new Payload(1L, digest, "the doc", image),
				new Payload(1L, new byte[] { 1, 2, 3, (byte) 0xFE }, "the doc", image),
				new Payload(1L, digest, "the dog", image),
				new Payload(1L, digest, "the doc", new byte[] { 9, 8, 7, 1 }),
				new Payload(1L, null, "the doc", image),
				new Payload(1L, digest, null, image),
				new Payload(1L, digest, "the doc", null));
	}

	@Test
	@DisplayName("a CLOB above 32,767 characters, which differs in its last one")
	void a_long_clob() {
		String doc = "x".repeat(40_000);
		matches(Args.class, args, Args::takesPayload, new Payload(1L, null, doc + "a", null),
				new Payload(1L, null, doc + "b", null));
	}

	@Test
	@DisplayName("intervals, a BINARY_DOUBLE, a BINARY_FLOAT, a CHAR and national text, a NCLOB included")
	void other_scalars() {
		Measure measure = new Measure(1L, new BigDecimal("5.50"), Duration.ofDays(2).plusMillis(300), Period.of(1, 2, 0),
				1.5, 0.25f, "ABC", "ação 日本", "nota ação 日本");
		matches(Args.class, args, Args::takesMeasure, measure,
				new Measure(1L, new BigDecimal("5.51"), measure.days(), measure.months(), 1.5, 0.25f, "ABC",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days().plusMillis(1), measure.months(), 1.5, 0.25f, "ABC",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days(), Period.of(1, 3, 0), 1.5, 0.25f, "ABC",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), 1.25, 0.25f, "ABC",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), 1.5, 0.5f, "ABC",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), 1.5, 0.25f, "ABD",
						measure.name(), measure.note()),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), 1.5, 0.25f, "ABC",
						"ação 日夲", measure.note()),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), 1.5, 0.25f, "ABC",
						measure.name(), "nota ação 日夲"),
				new Measure(1L, measure.amount(), measure.days(), measure.months(), null, null, null, null, null));
	}

	@Test
	@DisplayName("a BINARY_DOUBLE beyond NUMBER's range, very large or very small, told apart by eq and eqIgnoringFields")
	void binary_double_beyond_number() {
		// NUMBER holds about 1E-130 to 1E+126: as one, 1E+200 and 1E+308 were the same, and 1E-200 and 0 (#357)
		double[] weights = { 1e200, Double.MAX_VALUE, 1e-200, Double.MIN_VALUE, 0d };
		for (int i = 0; i < weights.length; i++) {
			if (i > 0) {
				// a test's edition per weight, so that each verify counts its own calls
				mocks.end();
				begin();
			}
			Measure value = weighing(weights[i]);
			Measure[] others = new Measure[weights.length - 1];
			for (int j = 0, k = 0; j < weights.length; j++) {
				if (j != i) {
					others[k++] = weighing(weights[j]);
				}
			}
			matches(Args.class, args, Args::takesMeasure, value, others);
			mocks.end();
			begin();

			Args mock = mocks.mock(Args.class);
			when(mock.takesMeasure(PlsqlMocks.eqIgnoringFields(value, "amount"))).thenReturn(BigDecimal.TEN);
			assertThat(args.takesMeasure(value)).isEqualByComparingTo("10");
			for (Measure other : others) {
				assertThatThrownBy(() -> args.takesMeasure(other)).as("%s against %s", other.weight(), value.weight())
						.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
								e -> assertThat(e.getCode()).isEqualTo(20999));
			}
			verify(mock).takesMeasure(PlsqlMocks.eqIgnoringFields(value, "amount"));
			for (Measure other : others) {
				verify(mock).takesMeasure(PlsqlMocks.eqIgnoringFields(other, "amount"));
			}
		}
	}

	private static Measure weighing(double weight) {
		return new Measure(1L, BigDecimal.ONE, Duration.ZERO, Period.ZERO, weight, 1f, "ABC", "n", "note");
	}

	@Test
	@DisplayName("a number by its value, whatever its scale in Java, and a CHAR whatever its padding")
	void equal_as_the_database_holds_them() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesMeasure(measure(new BigDecimal("5.5"), "AB"))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesMeasure(measure(new BigDecimal("5.50"), "AB "))).isEqualByComparingTo("1");
		verify(mock).takesMeasure(measure(new BigDecimal("5.500"), "AB"));
		verify(mock, never()).takesMeasure(measure(new BigDecimal("5.51"), "AB"));
	}

	@Test
	@DisplayName("a BINARY_DOUBLE and a BINARY_FLOAT that are not finite, each apart from the others")
	void not_finite() {
		matches(Args.class, args, Args::takesMeasure, floating(Double.NaN, Float.NaN),
				floating(Double.POSITIVE_INFINITY, Float.NaN),
				floating(Double.NEGATIVE_INFINITY, Float.NaN),
				floating(Double.NaN, Float.POSITIVE_INFINITY),
				floating(Double.NaN, Float.NEGATIVE_INFINITY));
	}

	@Test
	@DisplayName("a BOOLEAN, on Oracle 23ai: TRUE, FALSE and NULL each apart")
	void a_boolean() throws SQLException {
		try (Connection connection = dataSource.getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() >= 23, "a BOOLEAN attribute needs 23ai");
		}
		matches(FlagArgs.class, PlsqlPackages.create(FlagArgs.class, dataSource), FlagArgs::takesFlag,
				new Flag(1L, true), new Flag(1L, false), new Flag(1L, null));
	}

	@Test
	@DisplayName("a failed verify shows each attribute as the database holds it")
	void failure_shows_the_attributes() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesEvent(PlsqlMocks.any())).thenReturn(BigDecimal.ONE);
		args.takesEvent(new Event(1L, HAPPENED, STAMPED_AT));

		assertThatThrownBy(() -> verify(mock).takesEvent(new Event(2L, HAPPENED, STAMPED_AT)))
				.hasMessageEndingWith("in order:\n  1. ({\"ID\":1,\"HAPPENED\":\"2017-04-05T10:20:30\","
						+ "\"STAMPED_AT\":\"2017-04-05T10:20:30.123456000\"})");
	}

	@Test
	@DisplayName("national text in a nested table, by its characters, an emoji included")
	void national_elements() {
		matches(Args.class, args, Args::takesNames, List.of("ação", "日本😀"), List.of("ação", "日本😁"),
				List.of("acao", "日本😀"));
	}

	@Test
	@DisplayName("a failed verify shows national text as text, an attribute and an element, written as the hexadecimal"
			+ " of its AL16UTF16 bytes under $nchar for the comparison")
	void failure_shows_national_text() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesMeasure(PlsqlMocks.any())).thenReturn(BigDecimal.ONE);
		when(mock.takesNames(PlsqlMocks.any())).thenReturn(BigDecimal.ONE);
		args.takesMeasure(new Measure(1L, null, null, null, null, null, null, "ação 日本😀", "nota"));
		args.takesNames(List.of("ação", "日本"));

		assertThatThrownBy(() -> verify(mock).takesMeasure(measure(BigDecimal.ONE, null)))
				.hasMessageEndingWith("in order:\n  1. ({\"ID\":1,\"AMOUNT\":null,\"DAYS\":null,\"MONTHS\":null,"
						+ "\"WEIGHT\":null,\"RATIO\":null,\"CODE\":null,\"NAME\":\"ação 日本😀\",\"NOTE\":\"nota\"})");
		assertThatThrownBy(() -> verify(mock).takesNames(List.of()))
				.hasMessageEndingWith("in order:\n  1. ([\"ação\",\"日本\"])");
	}

	private static Measure measure(BigDecimal amount, String code) {
		return new Measure(1L, amount, null, null, null, null, code, null, null);
	}

	private static Measure floating(Double weight, Float ratio) {
		return new Measure(1L, null, null, null, weight, ratio, null, null, null);
	}
}
