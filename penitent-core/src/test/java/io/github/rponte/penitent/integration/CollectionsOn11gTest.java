package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code TABLE OF} and a {@code VARRAY} a package declares where the driver binds no such type, Oracle 11.2 (#452):
 * a routine's goes through lists the driver binds, each element whole, by its family, in every direction, a RECORD's
 * by its fields; what does not fit a list is refused, naming it; a {@code @PlsqlBlock}'s is refused before the call.
 * Each family round-trips its limits: a number of 38 digits, a text of 4,000 bytes, a {@code RAW} of 2,000, a date
 * and a timestamp before Christ, nanoseconds, an hour the JVM's zone skips, a region and an offset, a negative
 * interval, NaN and the infinities.
 *
 * <p>On 11.2 it runs on the database's own connections; on 12c, on connections whose metadata reports 11.2, a pool of
 * their own, which take the same way. From 18c on, which describes a package's types only in {@code ALL_PLSQL_*},
 * not in {@code ALL_ARGUMENTS}, where 11.2's dialect reads them, it is skipped.
 */
class CollectionsOn11gTest extends OracleIntegrationTest {

	record Inner(String code, BigDecimal qty) {
	}

	record Pair(BigDecimal n, String s) {
	}

	record Keyed(Long id, Map<Integer, BigDecimal> seen, Map<Integer, Pair> lines) {
	}

	record Point(BigDecimal x, LocalDateTime stamp, List<String> names) {
	}

	record Spot(Long id, Point point, List<String> tags) {
	}

	record Holder(Long id, List<String> tags, List<String> names, List<List<BigDecimal>> grid) {
	}

	record Line(Long id, Boolean flag, LocalDateTime stamp, ZonedDateTime zoned, byte[] bytes, Inner inner) {
	}

	@PlsqlPackage("CFO_PKG")
	interface Lists {
		@PlsqlRoutine("ECHO_NUMS") List<BigDecimal> numbers(List<BigDecimal> p);

		@PlsqlRoutine("ECHO_FLAGS") List<Boolean> flags(List<Boolean> p);

		@PlsqlRoutine("ECHO_TEXTS") List<String> texts(List<String> p);

		@PlsqlRoutine("ECHO_NTEXTS") List<String> nationalTexts(List<String> p);

		@PlsqlRoutine("ECHO_RAWS") List<byte[]> raws(List<byte[]> p);

		@PlsqlRoutine("ECHO_DATES") List<LocalDateTime> dates(List<LocalDateTime> p);

		@PlsqlRoutine("ECHO_STAMPS") List<LocalDateTime> timestamps(List<LocalDateTime> p);

		@PlsqlRoutine("ECHO_ZONED") List<ZonedDateTime> zoned(List<ZonedDateTime> p);

		@PlsqlRoutine("ECHO_LOCAL") List<OffsetDateTime> local(List<OffsetDateTime> p);

		@PlsqlRoutine("ECHO_DS") List<Duration> dayToSecond(List<Duration> p);

		@PlsqlRoutine("ECHO_YM") List<Period> yearToMonth(List<Period> p);

		@PlsqlRoutine("ECHO_DOUBLES") List<Double> doubles(List<Double> p);

		@PlsqlRoutine("ECHO_FLOATS") List<Float> floats(List<Float> p);

		@PlsqlRoutine("ECHO_VNUMS") List<BigDecimal> varray(List<BigDecimal> p);

		@PlsqlRoutine("ECHO_LINES") List<Line> lines(List<Line> p);

		@PlsqlRoutine("GIVE") void give(int n, PlsqlOut<List<BigDecimal>> p);

		@PlsqlRoutine("BUMP") void bump(PlsqlOut<List<Line>> p);

		@PlsqlRoutine("SPARSE") List<BigDecimal> sparse();

		@PlsqlRoutine("COUNT_OF") BigDecimal countOf(List<BigDecimal> p);

		@PlsqlRoutine("LONG_TEXTS") List<String> longTexts(int length);

		@PlsqlRoutine("ECHO_CLOBS") List<String> clobs(List<String> p);

		@PlsqlRoutine("ECHO_MATRIX") List<List<BigDecimal>> matrix(List<List<BigDecimal>> p);

		@PlsqlRoutine("ECHO_HOLDER") Holder holder(Holder p);

		@PlsqlRoutine("ECHO_HOLDERS") List<Holder> holders(List<Holder> p);

		@PlsqlRoutine("GROW") void grow(PlsqlOut<Holder> p);

		@PlsqlRoutine("ECHO_POINTS") List<Point> points(List<Point> p);

		@PlsqlRoutine("ECHO_SPOT") Spot spot(Spot p);

		@PlsqlRoutine("ECHO_IB_NUMS") Map<Integer, BigDecimal> ibNumbers(Map<Integer, BigDecimal> p);

		@PlsqlRoutine("ECHO_IB_NUMS") List<BigDecimal> ibNumbersAsList(List<BigDecimal> p);

		@PlsqlRoutine("ECHO_IB_NAMES") Map<String, BigDecimal> ibNames(Map<String, BigDecimal> p);

		@PlsqlRoutine("IB_WIDE_COUNT") BigDecimal ibWideCount(Map<String, BigDecimal> p);

		@PlsqlRoutine("IB_CLOBS_COUNT") BigDecimal ibClobsCount(Map<Integer, String> p);

		@PlsqlRoutine("ECHO_KEYED") Keyed keyed(Keyed p);

		@PlsqlRoutine("ADD_IB") void addIb(PlsqlOut<Map<Integer, BigDecimal>> p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := cfo_pkg.count_of(:p); end;")
		BigDecimal countOf(@PlsqlType("CFO_PKG.NUMS_T") List<BigDecimal> p);

		@PlsqlBlock(value = "declare l cfo_pkg.ib_nums_t; begin l(3) := 7; :result := l; end;",
				resultType = "CFO_PKG.IB_NUMS_T")
		List<BigDecimal> ibNumbers();
	}

	private static HikariDataSource pool;

	private static DataSource on11g;

	@BeforeAll
	static void create() throws SQLException {
		if (DATABASE_MAJOR_VERSION == 12) {
			pool = newPool();
			on11g = OtherVersions.reporting(pool, Map.of("getDatabaseMajorVersion", 11,
					"getDatabaseMinorVersion", 2));
		} else {
			on11g = DATA_SOURCE;
		}
		String[][] types = { { "NUMS_T", "NUMBER" }, { "FLAGS_T", "BOOLEAN" }, { "TEXTS_T", "VARCHAR2(32767)" },
				{ "NTEXTS_T", "NVARCHAR2(2000)" }, { "RAWS_T", "RAW(32767)" }, { "DATES_T", "DATE" },
				{ "STAMPS_T", "TIMESTAMP(9)" }, { "ZONED_T", "TIMESTAMP(9) WITH TIME ZONE" },
				{ "LOCAL_T", "TIMESTAMP(9) WITH LOCAL TIME ZONE" }, { "DS_T", "INTERVAL DAY(9) TO SECOND(9)" },
				{ "YM_T", "INTERVAL YEAR(9) TO MONTH" }, { "DOUBLES_T", "BINARY_DOUBLE" },
				{ "FLOATS_T", "BINARY_FLOAT" }, { "CLOBS_T", "CLOB" } };
		StringBuilder spec = new StringBuilder("CREATE OR REPLACE PACKAGE cfo_pkg AS");
		StringBuilder body = new StringBuilder("CREATE OR REPLACE PACKAGE BODY cfo_pkg AS");
		for (String[] type : types) {
			String name = type[0].substring(0, type[0].length() - 2);
			spec.append(" TYPE ").append(type[0]).append(" IS TABLE OF ").append(type[1]).append(';')
					.append(" FUNCTION echo_").append(name).append("(p ").append(type[0]).append(") RETURN ")
					.append(type[0]).append(';');
			body.append(" FUNCTION echo_").append(name).append("(p ").append(type[0]).append(") RETURN ")
					.append(type[0]).append(" IS BEGIN RETURN p; END;");
		}
		spec.append(" TYPE vnums_t IS VARRAY(5) OF NUMBER; FUNCTION echo_vnums(p vnums_t) RETURN vnums_t;"
				+ " TYPE inner_t IS RECORD (code VARCHAR2(10), qty NUMBER);"
				+ " TYPE line_t IS RECORD (id NUMBER, flag BOOLEAN, stamp TIMESTAMP(9), zoned TIMESTAMP(9) WITH TIME ZONE,"
				+ " bytes RAW(100), inner inner_t);"
				+ " TYPE lines_t IS TABLE OF line_t;"
				+ " FUNCTION echo_lines(p lines_t) RETURN lines_t;"
				+ " PROCEDURE give(n PLS_INTEGER, p OUT nums_t);"
				+ " PROCEDURE bump(p IN OUT lines_t);"
				+ " FUNCTION sparse RETURN nums_t;"
				+ " FUNCTION count_of(p nums_t) RETURN NUMBER;"
				+ " FUNCTION long_texts(n PLS_INTEGER) RETURN texts_t;");
		body.append(" FUNCTION echo_vnums(p vnums_t) RETURN vnums_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_lines(p lines_t) RETURN lines_t IS BEGIN RETURN p; END;"
				+ " PROCEDURE give(n PLS_INTEGER, p OUT nums_t) IS BEGIN IF n >= 0 THEN p := nums_t();"
				+ " FOR i IN 1 .. n LOOP p.EXTEND; p(i) := i; END LOOP; END IF; END;"
				+ " PROCEDURE bump(p IN OUT lines_t) IS BEGIN FOR i IN 1 .. p.COUNT LOOP p(i).id := p(i).id + 1;"
				+ " p(i).flag := NOT p(i).flag; p(i).inner.qty := p(i).inner.qty * 2; END LOOP;"
				+ " p.EXTEND; p(p.LAST).id := 99; END;"
				+ " FUNCTION sparse RETURN nums_t IS r nums_t := nums_t(1, 2, 3, 4); BEGIN r.DELETE(2); RETURN r; END;"
				+ " FUNCTION count_of(p nums_t) RETURN NUMBER IS BEGIN RETURN CASE WHEN p IS NULL THEN -1"
				+ " ELSE p.COUNT END; END;"
				+ " FUNCTION long_texts(n PLS_INTEGER) RETURN texts_t IS BEGIN"
				+ " RETURN texts_t('short', RPAD('x', n, 'x')); END;");
		spec.append(" TYPE matrix_t IS TABLE OF nums_t; FUNCTION echo_matrix(p matrix_t) RETURN matrix_t;"
				+ " TYPE tags_t IS TABLE OF VARCHAR2(20);"
				+ " TYPE holder_t IS RECORD (id NUMBER, tags tags_t, names cfo_names_t, grid matrix_t);"
				+ " TYPE holders_t IS TABLE OF holder_t;"
				+ " FUNCTION echo_holder(p holder_t) RETURN holder_t; FUNCTION echo_holders(p holders_t) RETURN holders_t;"
				+ " PROCEDURE grow(p IN OUT holder_t);"
				+ " TYPE points_t IS TABLE OF cfo_point_t; FUNCTION echo_points(p points_t) RETURN points_t;"
				+ " TYPE spot_t IS RECORD (id NUMBER, point cfo_point_t, tags tags_t);"
				+ " FUNCTION echo_spot(p spot_t) RETURN spot_t;"
				+ " TYPE ib_nums_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER; TYPE ib_names_t IS TABLE OF NUMBER INDEX BY"
				+ " VARCHAR2(5); TYPE ib_wide_t IS TABLE OF NUMBER INDEX BY VARCHAR2(32767);"
				+ " TYPE ib_clobs_t IS TABLE OF CLOB INDEX BY PLS_INTEGER; TYPE ib_pair_t IS RECORD (n NUMBER, s VARCHAR2(10));"
				+ " TYPE ib_lines_t IS TABLE OF ib_pair_t INDEX BY PLS_INTEGER; TYPE keyed_t IS RECORD (id NUMBER, seen ib_nums_t, lines ib_lines_t);"
				+ " FUNCTION echo_ib_nums(p ib_nums_t) RETURN ib_nums_t; FUNCTION echo_ib_names(p ib_names_t)"
				+ " RETURN ib_names_t; FUNCTION ib_wide_count(p ib_wide_t) RETURN NUMBER;"
				+ " FUNCTION ib_clobs_count(p ib_clobs_t) RETURN NUMBER; FUNCTION echo_keyed(p keyed_t) RETURN keyed_t;"
				+ " PROCEDURE add_ib(p IN OUT ib_nums_t); END;");
		body.append(" FUNCTION echo_matrix(p matrix_t) RETURN matrix_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_holder(p holder_t) RETURN holder_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_holders(p holders_t) RETURN holders_t IS BEGIN RETURN p; END;"
				+ " PROCEDURE grow(p IN OUT holder_t) IS BEGIN p.id := p.id + 1; IF p.tags IS NULL THEN p.tags := tags_t(); END IF;"
				+ " p.tags.EXTEND; p.tags(p.tags.LAST) := 'grown'; p.names := NULL;"
				+ " p.grid.EXTEND; p.grid(p.grid.LAST) := nums_t(7, 8); END;"
				+ " FUNCTION echo_points(p points_t) RETURN points_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_spot(p spot_t) RETURN spot_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_ib_nums(p ib_nums_t) RETURN ib_nums_t IS BEGIN RETURN p; END;"
				+ " FUNCTION echo_ib_names(p ib_names_t) RETURN ib_names_t IS BEGIN RETURN p; END;"
				+ " FUNCTION ib_wide_count(p ib_wide_t) RETURN NUMBER IS BEGIN RETURN p.COUNT; END;"
				+ " FUNCTION ib_clobs_count(p ib_clobs_t) RETURN NUMBER IS BEGIN RETURN p.COUNT; END;"
				+ " FUNCTION echo_keyed(p keyed_t) RETURN keyed_t IS BEGIN RETURN p; END;"
				+ " PROCEDURE add_ib(p IN OUT ib_nums_t) IS BEGIN p(-7) := p.COUNT; END; END;");
		execute("CREATE OR REPLACE TYPE cfo_names_t AS TABLE OF VARCHAR2(20)",
				"CREATE OR REPLACE TYPE cfo_point_t AS OBJECT (x NUMBER, stamp DATE, names cfo_names_t)",
				spec.toString(), body.toString());
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet errors = s.executeQuery("SELECT type || ' ' || line || ': ' || text FROM user_errors"
						+ " WHERE name = 'CFO_PKG'")) {
			StringBuilder found = new StringBuilder();
			while (errors.next()) {
				found.append(errors.getString(1)).append('\n');
			}
			assertThat(found.toString()).as("the package's errors").isEmpty();
		}
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE cfo_pkg", "DROP TYPE cfo_point_t", "DROP TYPE cfo_names_t");
		if (pool != null) {
			pool.close();
		}
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@BeforeEach
	void notAfter12c() {
		assumeTrue(DATABASE_MAJOR_VERSION <= 12, "18c and later describe a package's types only in ALL_PLSQL_*");
	}

	private Lists lists() {
		return PlsqlPackages.create(Lists.class, on11g);
	}

	private static <T> List<T> of(T... values) {
		return Arrays.asList(values);
	}

	@Test
	@DisplayName("numbers, 38 digits, the extremes of NUMBER and NULL; BOOLEAN TRUE, FALSE and NULL")
	void numbers_and_flags() {
		List<BigDecimal> numbers = of(new BigDecimal("12345678901234567890123456789012345678"),
				new BigDecimal("-1.5"), null, new BigDecimal("9.99E+125"), new BigDecimal("1E-130"), BigDecimal.ZERO);
		List<BigDecimal> back = lists().numbers(numbers);
		assertThat(back).hasSize(numbers.size());
		for (int i = 0; i < numbers.size(); i++) {
			if (numbers.get(i) == null) {
				assertThat(back.get(i)).isNull();
			} else {
				assertThat(back.get(i)).isEqualByComparingTo(numbers.get(i));
			}
		}
		assertThat(lists().flags(of(true, false, null))).containsExactly(true, false, null);
	}

	@Test
	@DisplayName("texts of 4,000 bytes, accents, national texts beyond Latin, and NULL")
	void texts() {
		List<String> texts = of("a".repeat(4000), "ação", "", null, "ç".repeat(2000));
		assertThat(lists().texts(texts)).containsExactly("a".repeat(4000), "ação", null, null, "ç".repeat(2000));
		assertThat(lists().nationalTexts(of("日本語", "ação 😀", null))).containsExactly("日本語", "ação 😀", null);
	}

	@Test
	@DisplayName("RAW of 2,000 bytes, every byte value, and NULL")
	void raws() {
		byte[] every = new byte[256];
		for (int i = 0; i < every.length; i++) {
			every[i] = (byte) i;
		}
		byte[] longest = new byte[2000];
		Arrays.fill(longest, (byte) 0xAB);
		List<byte[]> back = lists().raws(of(every, longest, null));
		assertThat(back.get(0)).isEqualTo(every);
		assertThat(back.get(1)).isEqualTo(longest);
		assertThat(back.get(2)).isNull();
	}

	private static final LocalDateTime BEFORE_CHRIST = LocalDateTime.of(-43, 3, 15, 10, 0, 0);

	@Test
	@DisplayName("DATE and TIMESTAMP(9): before Christ, nanoseconds, 1582's calendar change, an hour a zone skips")
	void dates_and_timestamps() {
		List<LocalDateTime> dates = of(BEFORE_CHRIST, LocalDateTime.of(1582, 10, 4, 23, 59, 59),
				LocalDateTime.of(2025, 3, 9, 2, 30, 15), LocalDateTime.of(9999, 12, 31, 23, 59, 59), null);
		assertThat(lists().dates(dates)).isEqualTo(dates);
		List<LocalDateTime> stamps = of(BEFORE_CHRIST.withNano(123456789), LocalDateTime.of(2025, 3, 9, 2, 30, 15, 500),
				LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999999999), LocalDateTime.of(1, 1, 1, 0, 0), null);
		assertThat(lists().timestamps(stamps)).isEqualTo(stamps);
	}

	@Test
	@DisplayName("TIMESTAMP WITH TIME ZONE keeps its region or its offset and its nanoseconds; with a local one, its"
			+ " instant")
	void time_zones() {
		List<ZonedDateTime> zoned = of(ZonedDateTime.of(2025, 3, 9, 2, 30, 15, 123456789, ZoneId.of("America/Sao_Paulo")),
				ZonedDateTime.of(2025, 11, 2, 1, 30, 0, 0, ZoneId.of("America/New_York")),
				ZonedDateTime.of(1900, 1, 1, 0, 0, 0, 1, ZoneOffset.ofHoursMinutes(5, 30)),
				ZonedDateTime.of(2026, 12, 30, 23, 0, 0, 0, ZoneOffset.UTC), null);
		List<ZonedDateTime> back = lists().zoned(zoned);
		assertThat(back).hasSize(zoned.size());
		for (int i = 0; i < zoned.size() - 1; i++) {
			assertThat(back.get(i).toInstant()).isEqualTo(zoned.get(i).toInstant());
			assertThat(back.get(i).toLocalDateTime()).isEqualTo(zoned.get(i).toLocalDateTime());
		}
		assertThat(back.get(0).getZone()).isEqualTo(ZoneId.of("America/Sao_Paulo"));
		assertThat(back.get(1).getZone()).isEqualTo(ZoneId.of("America/New_York"));
		assertThat(back.get(2).getOffset()).isEqualTo(ZoneOffset.ofHoursMinutes(5, 30));
		assertThat(back.get(4)).isNull();

		List<OffsetDateTime> local = of(OffsetDateTime.of(2025, 3, 9, 2, 30, 15, 987654321, ZoneOffset.ofHours(-3)),
				OffsetDateTime.of(1900, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC), null);
		List<OffsetDateTime> localBack = lists().local(local);
		assertThat(localBack.get(0).toInstant()).isEqualTo(local.get(0).toInstant());
		assertThat(localBack.get(1).toInstant()).isEqualTo(local.get(1).toInstant());
		assertThat(localBack.get(2)).isNull();
	}

	@Test
	@DisplayName("INTERVALs, negative, of 9 digits of days and years, with nanoseconds")
	void intervals() {
		List<Duration> durations = of(Duration.ofDays(-999999999).minusNanos(999999999),
				Duration.ofDays(3).plusHours(4).plusMinutes(5).plusSeconds(6).plusNanos(7), Duration.ZERO, null);
		assertThat(lists().dayToSecond(durations)).isEqualTo(durations);
		List<Period> periods = of(Period.of(-999999999, -11, 0), Period.of(1, 2, 0), Period.ZERO, null);
		assertThat(lists().yearToMonth(periods)).isEqualTo(periods);
	}

	@Test
	@DisplayName("BINARY_DOUBLE and BINARY_FLOAT bit for bit: NaN, the infinities and their extremes; -0 as Oracle"
			+ " keeps it, 0")
	void binary_floating_point() {
		List<Double> doubles = of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE,
				Double.MIN_VALUE, 0.1, null);
		assertThat(lists().doubles(doubles)).isEqualTo(doubles);
		// Oracle's own: -0 is stored as 0, as a BINARY_DOUBLE bound by the driver is
		assertThat(lists().doubles(of(-0.0))).containsExactly(0.0);
		List<Float> floats = of(Float.NaN, Float.NEGATIVE_INFINITY, Float.MAX_VALUE, Float.MIN_VALUE, 0.1f, null);
		assertThat(lists().floats(floats)).isEqualTo(floats);
	}

	@Test
	@DisplayName("a NULL collection and an empty one stay apart, both ways; a VARRAY; and a sparse one read in order")
	void null_empty_varray_and_sparse() {
		assertThat(lists().countOf(null)).isEqualByComparingTo("-1");
		assertThat(lists().countOf(List.of())).isEqualByComparingTo("0");
		assertThat(lists().numbers(null)).isNull();
		assertThat(lists().numbers(List.of())).isEmpty();

		PlsqlOut<List<BigDecimal>> none = new PlsqlOut<>();
		lists().give(-1, none);
		assertThat(none.get()).isNull();
		PlsqlOut<List<BigDecimal>> empty = new PlsqlOut<>();
		lists().give(0, empty);
		assertThat(empty.get()).isEmpty();
		PlsqlOut<List<BigDecimal>> three = new PlsqlOut<>();
		lists().give(3, three);
		assertThat(three.get()).extracting(BigDecimal::intValue).containsExactly(1, 2, 3);

		assertThat(lists().varray(of(BigDecimal.ONE, null, BigDecimal.TEN))).hasSize(3);
		assertThatThrownBy(() -> lists().varray(Collections.nCopies(6, BigDecimal.ONE)))
				.hasMessageContaining("ORA-06532");
		assertThat(lists().sparse()).extracting(BigDecimal::intValue).containsExactly(1, 3, 4);
	}

	private static Line line(long id, Boolean flag) {
		return new Line(id, flag, BEFORE_CHRIST.withNano(5),
				ZonedDateTime.of(2025, 3, 9, 2, 30, 15, 0, ZoneId.of("America/Sao_Paulo")), new byte[] { 1, (byte) 0xFF },
				new Inner("c" + id, new BigDecimal("2.5")));
	}

	@Test
	@DisplayName("a TABLE OF RECORD, by its fields, a nested RECORD's too, both ways and as an IN OUT that grows")
	void records() {
		List<Line> lines = of(line(1, true), line(2, null), new Line(3L, false, null, null, null, null));
		List<Line> back = lists().lines(lines);
		assertThat(back).usingRecursiveFieldByFieldElementComparatorIgnoringFields("bytes", "zoned")
				.isEqualTo(of(line(1, true), line(2, null), new Line(3L, false, null, null, null, new Inner(null, null))));
		assertThat(back.get(0).bytes()).isEqualTo(new byte[] { 1, (byte) 0xFF });
		assertThat(back.get(0).zoned()).isEqualTo(line(1, true).zoned());

		PlsqlOut<List<Line>> inOut = PlsqlOut.of(new ArrayList<>(of(line(1, true))));
		lists().bump(inOut);
		assertThat(inOut.get()).hasSize(2);
		assertThat(inOut.get().get(0).id()).isEqualTo(2L);
		assertThat(inOut.get().get(0).flag()).isFalse();
		assertThat(inOut.get().get(0).inner().qty()).isEqualByComparingTo("5");
		assertThat(inOut.get().get(1).id()).isEqualTo(99L);
	}

	private static List<BigDecimal> numbers(int... values) {
		return Arrays.stream(values).mapToObj(BigDecimal::valueOf).toList();
	}

	@Test
	@DisplayName("a TABLE OF TABLE OF: inner NULL and empty ones kept apart, in order")
	void collection_of_collections() {
		List<List<BigDecimal>> matrix = of(numbers(1, 2), null, List.of(), numbers(3), Arrays.asList((BigDecimal) null));
		assertThat(lists().matrix(matrix)).isEqualTo(matrix);
		assertThat(lists().matrix(List.of())).isEmpty();
		assertThat(lists().matrix(null)).isNull();
	}

	private static Holder holder(long id) {
		return new Holder(id, of("a", null, "c"), of("x", "y"), of(numbers(1), null, List.of()));
	}

	@Test
	@DisplayName("a RECORD with collection fields, a package's, a schema's and a TABLE OF TABLE OF, both ways, NULL"
			+ " and empty ones apart, and as an IN OUT that grows them")
	void record_with_collections() {
		assertThat(lists().holder(holder(1))).isEqualTo(holder(1));
		Holder empties = new Holder(2L, List.of(), List.of(), List.of());
		assertThat(lists().holder(empties)).isEqualTo(empties);
		Holder nulls = new Holder(3L, null, null, null);
		assertThat(lists().holder(nulls)).isEqualTo(nulls);
		assertThat(lists().holder(null)).isEqualTo(new Holder(null, null, null, null));

		PlsqlOut<Holder> inOut = PlsqlOut.of(holder(5));
		lists().grow(inOut);
		assertThat(inOut.get()).isEqualTo(new Holder(6L, of("a", null, "c", "grown"), null,
				of(numbers(1), null, List.of(), numbers(7, 8))));
	}

	@Test
	@DisplayName("a TABLE OF RECORD with collection fields, each element's its own")
	void collection_of_records_with_collections() {
		List<Holder> holders = of(holder(1), new Holder(2L, null, List.of(), null), holder(3));
		assertThat(lists().holders(holders)).isEqualTo(holders);
	}

	@Test
	@DisplayName("an INDEX BY PLS_INTEGER at its keys, sparse and negative, both ways, as a List from 1 too, and IN OUT")
	void index_by_numbers() {
		Map<Integer, BigDecimal> sparse = new java.util.LinkedHashMap<>();
		sparse.put(-5, BigDecimal.ONE);
		sparse.put(3, null);
		sparse.put(1_000_000, BigDecimal.TEN);
		assertThat(lists().ibNumbers(sparse)).containsExactlyEntriesOf(sparse);
		assertThat(lists().ibNumbers(Map.of())).isEmpty();
		assertThat(lists().ibNumbersAsList(List.of(BigDecimal.ONE, BigDecimal.TEN)))
				.containsExactly(BigDecimal.ONE, BigDecimal.TEN);

		PlsqlOut<Map<Integer, BigDecimal>> inOut = PlsqlOut.of(Map.of(2, BigDecimal.ONE));
		lists().addIb(inOut);
		assertThat(inOut.get()).containsExactly(Map.entry(-7, BigDecimal.ONE), Map.entry(2, BigDecimal.ONE));
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 at its keys, in Oracle's order; a key longer than it declares, or above the"
			+ " 4,000 bytes of its list, refused, naming it")
	void index_by_texts() {
		Map<String, BigDecimal> named = new java.util.LinkedHashMap<>();
		named.put("b", BigDecimal.ONE);
		named.put("a", null);
		named.put("ç", BigDecimal.TEN);
		java.util.List<Map.Entry<String, BigDecimal>> ordered = new java.util.ArrayList<>(List.of(
				Map.entry("b", BigDecimal.ONE), Map.entry("ç", BigDecimal.TEN)));
		ordered.add(0, new java.util.AbstractMap.SimpleEntry<>("a", null));
		assertThat(lists().ibNames(named).entrySet()).containsExactlyElementsOf(ordered);

		assertThatThrownBy(() -> lists().ibNames(Map.of("toolong", BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is INDEX BY VARCHAR2(5), and the key 'toolong' does not fit it");
		assertThat(lists().ibWideCount(Map.of("x".repeat(4000), BigDecimal.ONE))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> lists().ibWideCount(Map.of("x".repeat(4001), BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("a key of 4001 bytes")
				.hasMessageContaining("keys of at most 4,000 bytes");
	}

	@Test
	@DisplayName("a RECORD with INDEX BY fields, of numbers and of RECORDs, both ways")
	void index_by_in_a_record() {
		Map<Integer, Pair> lines = new java.util.LinkedHashMap<>();
		lines.put(-1, new Pair(BigDecimal.ONE, "one"));
		lines.put(9, new Pair(null, null));
		Keyed keyed = new Keyed(1L, Map.of(-3, BigDecimal.ONE), lines);
		assertThat(lists().keyed(keyed)).isEqualTo(keyed);
		Keyed empty = new Keyed(2L, Map.of(), Map.of());
		assertThat(lists().keyed(empty)).isEqualTo(empty);
	}

	@Test
	@DisplayName("an INDEX BY of CLOB refused, naming it: no list holds a LOB")
	void index_by_refused() {
		assertThatThrownBy(() -> lists().ibClobsCount(Map.of(1, "x"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CFO_PKG.IB_CLOBS_T's element is CLOB, which no list holds");
	}

	private static Point point(int x) {
		return new Point(BigDecimal.valueOf(x), BEFORE_CHRIST, of("n" + x, null));
	}

	@Test
	@DisplayName("an OBJECT by its attributes, a schema collection among them: in a package's TABLE OF, NULL ones kept"
			+ " apart, and in a RECORD with a collection")
	void objects() {
		List<Point> points = of(point(1), null, new Point(null, null, null), new Point(BigDecimal.TEN, null, List.of()));
		assertThat(lists().points(points)).isEqualTo(points);
		Spot spot = new Spot(1L, point(2), of("t"));
		assertThat(lists().spot(spot)).isEqualTo(spot);
		Spot without = new Spot(2L, null, null);
		assertThat(lists().spot(without)).isEqualTo(without);
	}

	@Test
	@DisplayName("refused: more than 32,767 values at one level, counted across the elements")
	void limit_counted_across_elements() {
		List<BigDecimal> half = Collections.nCopies(20000, BigDecimal.ONE);
		assertThatThrownBy(() -> lists().matrix(of(half, half))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("holds 40000 values of one kind at one level");
		List<BigDecimal> fits = Collections.nCopies(16000, BigDecimal.ONE);
		assertThat(lists().matrix(of(fits, fits))).hasSize(2);
	}

	@Test
	@DisplayName("refused, naming it: a text above 4,000 bytes, sent and read; a RAW above 2,000; over 32,767"
			+ " elements; a CLOB element")
	void refused() {
		assertThatThrownBy(() -> lists().texts(of("a".repeat(4001)))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P of").hasMessageContaining("4001 bytes");
		assertThatThrownBy(() -> lists().longTexts(4001)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of").hasMessageContaining("does not fit the list");
		assertThat(lists().longTexts(4000)).containsExactly("short", "x".repeat(4000));
		assertThatThrownBy(() -> lists().raws(of(new byte[2001]))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("2001 bytes");
		assertThatThrownBy(() -> lists().numbers(Collections.nCopies(32768, BigDecimal.ONE)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("holds 32768 values");
		assertThat(lists().countOf(Collections.nCopies(32767, BigDecimal.ONE))).isEqualByComparingTo("32767");
		assertThatThrownBy(() -> lists().clobs(of("a"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CFO_PKG.CLOBS_T's element is CLOB, which no list holds");
	}

	@Test
	@DisplayName("a block's collection a package declares is refused before the call, naming the way around it")
	void block_refused() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, on11g);
		assertThatThrownBy(() -> blocks.countOf(of(BigDecimal.ONE))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter p is a PENITENT_IT_CORE.CFO_PKG.NUMS_T, a collection a package"
						+ " declares, which Oracle binds from 12c on")
				.hasMessageContaining("CREATE TYPE ... AS TABLE OF");
		assertThatThrownBy(() -> blocks.ibNumbers()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("PENITENT_IT_CORE.CFO_PKG.IB_NUMS_T, a collection a package declares, which"
						+ " Oracle binds from 12c on");
	}
}
