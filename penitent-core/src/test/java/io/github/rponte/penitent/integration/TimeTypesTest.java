package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TimeZone;
import java.util.function.Supplier;

import org.assertj.core.api.SoftAssertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A time of day and {@code java.sql.Date} (#204). {@code LocalTime}, {@code OffsetTime} and {@code java.sql.Time} have
 * no Oracle type to go to, so they are refused in every path, a block's binds and {@code :result} and a single-column
 * cursor included, where a block sent them with a date the driver made up, {@code 1970-01-01}, and a cursor read
 * them as a bean. {@code java.sql.Date} is a scalar in every path, read and sent by its date, without the JVM's time
 * zone: with the JVM in São Paulo, {@code 2018-11-04}, which has no midnight there, went as {@code 01:00}.
 */
class TimeTypesTest extends OracleIntegrationTest {

	/** Made with the JVM in São Paulo, as the application there would make it: its midnight does not exist. */
	private static java.sql.Date NO_MIDNIGHT;

	public record Row(java.sql.Date d) {
	}

	@PlsqlPackage("TTX_PKG")
	interface SqlDates {
		@PlsqlRoutine("D")
		java.sql.Date ret(int c);

		@PlsqlRoutine("D_OUT")
		void out(int c, PlsqlOut<java.sql.Date> p);

		@PlsqlRoutine("D_INOUT")
		void inOut(PlsqlOut<java.sql.Date> p);

		@PlsqlRoutine("D_IN")
		String in(java.sql.Date p);

		@PlsqlRoutine("OBJ")
		Row attribute(int c);

		@PlsqlRoutine("OBJ_IN")
		String attributeIn(Row p);

		@PlsqlRoutine("REC_OF")
		Row field(int c);

		@PlsqlRoutine("D_LIST")
		List<java.sql.Date> elements(int c);

		@PlsqlRoutine("D_LIST_IN")
		String elementsIn(List<java.sql.Date> p);

		@PlsqlRoutine("CUR")
		List<Row> column(int c);

		@PlsqlRoutine("CUR")
		List<java.sql.Date> singleColumn(int c);

		@PlsqlRoutine("TS_INOUT")
		void inOutTimestamp(PlsqlOut<java.sql.Date> p);
	}

	interface SqlDateBlocks {
		@PlsqlBlock("begin :result := ttx_pkg.d(:c); end;")
		java.sql.Date result(int c);

		@PlsqlBlock("begin :result := ttx_pkg.d_in(:p); end;")
		String bind(java.sql.Date p);
	}

	/** The same paths from a TIMESTAMP, for a java.sql.Date and for a LocalDate, which java.sql.Date follows. */
	@PlsqlPackage("TTX_PKG")
	interface FromTimestamp {
		@PlsqlRoutine("TS")
		java.sql.Date sqlDate(int c);

		@PlsqlRoutine("TS")
		LocalDate localDate(int c);

		@PlsqlRoutine("TS_LIST")
		List<java.sql.Date> sqlDates(int c);

		@PlsqlRoutine("TS_LIST")
		List<LocalDate> localDates(int c);

		@PlsqlRoutine("CUR_TS")
		List<java.sql.Date> sqlDateColumn(int c);

		@PlsqlRoutine("CUR_TS")
		List<LocalDate> localDateColumn(int c);
	}

	interface TimeBlocks {
		@PlsqlBlock("begin :result := ttx_pkg.d_in(:p); end;")
		String localTimeBind(LocalTime p);

		@PlsqlBlock("begin :result := ttx_pkg.d_in(:p); end;")
		String offsetTimeBind(OffsetTime p);

		@PlsqlBlock("begin :result := ttx_pkg.d_in(:p); end;")
		String sqlTimeBind(java.sql.Time p);

		@PlsqlBlock("begin :result := ttx_pkg.d(:c); end;")
		LocalTime localTimeResult(int c);

		@PlsqlBlock("begin :result := ttx_pkg.d(:c); end;")
		OffsetTime offsetTimeResult(int c);

		@PlsqlBlock("begin :result := ttx_pkg.d(:c); end;")
		java.sql.Time sqlTimeResult(int c);
	}

	@PlsqlPackage("TTX_PKG")
	interface TimeColumns {
		@PlsqlRoutine("CUR")
		List<LocalTime> localTimes(int c);

		@PlsqlRoutine("CUR")
		List<OffsetTime> offsetTimes(int c);

		@PlsqlRoutine("CUR")
		List<java.sql.Time> sqlTimes(int c);
	}

	/** Every Java date type as an IN OUT DATE and an IN OUT TIMESTAMP, which the driver refused when they differed. */
	@PlsqlPackage("TTX_PKG")
	interface InOuts {
		@PlsqlRoutine("D_INOUT")
		void dateLocalDate(PlsqlOut<LocalDate> p);

		@PlsqlRoutine("D_INOUT")
		void dateLocalDateTime(PlsqlOut<java.time.LocalDateTime> p);

		@PlsqlRoutine("D_INOUT")
		void dateTimestamp(PlsqlOut<java.sql.Timestamp> p);

		@PlsqlRoutine("D_INOUT")
		void dateUtilDate(PlsqlOut<java.util.Date> p);

		@PlsqlRoutine("D_INOUT")
		void dateSqlDate(PlsqlOut<java.sql.Date> p);

		@PlsqlRoutine("TS_INOUT")
		void timestampLocalDate(PlsqlOut<LocalDate> p);

		@PlsqlRoutine("TS_INOUT")
		void timestampLocalDateTime(PlsqlOut<java.time.LocalDateTime> p);

		@PlsqlRoutine("TS_INOUT")
		void timestampTimestamp(PlsqlOut<java.sql.Timestamp> p);

		@PlsqlRoutine("TS_INOUT")
		void timestampUtilDate(PlsqlOut<java.util.Date> p);

		@PlsqlRoutine("TS_INOUT")
		void timestampSqlDate(PlsqlOut<java.sql.Date> p);
	}

	@PlsqlPackage("TTX_PKG")
	interface ElementsWithATimeZone {
		@PlsqlRoutine("TZ_LIST_IN")
		String sqlDates(List<java.sql.Date> p);

		@PlsqlRoutine("TZ_LIST_IN")
		String utilDates(List<java.util.Date> p);

		@PlsqlRoutine("TZ_LIST_IN")
		String timestamps(List<java.sql.Timestamp> p);

		@PlsqlRoutine("LTZ_LIST_IN")
		String localTimeZone(List<java.sql.Date> p);
	}

	private static TimeZone original;
	private static HikariDataSource one;

	@BeforeAll
	static void create() {
		ddl("DROP PACKAGE ttx_pkg", "DROP TYPE ttx_t FORCE", "DROP TYPE ttx_d_list FORCE", "DROP TYPE ttx_ts_list FORCE",
				"DROP TYPE ttx_tz_list FORCE", "DROP TYPE ttx_ltz_list FORCE",
				"CREATE TYPE ttx_t AS OBJECT (d DATE)", "CREATE TYPE ttx_d_list AS TABLE OF DATE",
				"CREATE TYPE ttx_ts_list AS TABLE OF TIMESTAMP", "CREATE TYPE ttx_tz_list AS TABLE OF TIMESTAMP WITH TIME ZONE",
				"CREATE TYPE ttx_ltz_list AS TABLE OF TIMESTAMP WITH LOCAL TIME ZONE",
				"CREATE PACKAGE ttx_pkg AS calls NUMBER := 0; TYPE rec IS RECORD (d DATE);"
						+ " FUNCTION d(c NUMBER) RETURN DATE; FUNCTION ts(c NUMBER) RETURN TIMESTAMP;"
						+ " PROCEDURE d_out(c NUMBER, p OUT DATE); PROCEDURE d_inout(p IN OUT DATE);"
						+ " PROCEDURE ts_inout(p IN OUT TIMESTAMP); FUNCTION d_in(p DATE) RETURN VARCHAR2;"
						+ " FUNCTION obj(c NUMBER) RETURN ttx_t; FUNCTION obj_in(p ttx_t) RETURN VARCHAR2;"
						+ " FUNCTION rec_of(c NUMBER) RETURN rec; FUNCTION d_list(c NUMBER) RETURN ttx_d_list;"
						+ " FUNCTION d_list_in(p ttx_d_list) RETURN VARCHAR2; FUNCTION ts_list(c NUMBER) RETURN ttx_ts_list;"
						+ " FUNCTION tz_list_in(p ttx_tz_list) RETURN VARCHAR2; FUNCTION ltz_list_in(p ttx_ltz_list)"
						+ " RETURN VARCHAR2; FUNCTION cur(c NUMBER) RETURN SYS_REFCURSOR;"
						+ " FUNCTION cur_ts(c NUMBER) RETURN SYS_REFCURSOR; END;",
				"CREATE PACKAGE BODY ttx_pkg AS"
						+ " FUNCTION d(c NUMBER) RETURN DATE IS BEGIN calls := calls + 1; RETURN CASE c"
						+ " WHEN 1 THEN TO_DATE('2026-11-28 13:45:07', 'YYYY-MM-DD HH24:MI:SS') ELSE DATE '2018-11-04' END; END;"
						+ " FUNCTION ts(c NUMBER) RETURN TIMESTAMP IS BEGIN calls := calls + 1;"
						+ " RETURN TIMESTAMP '2026-11-28 13:45:07.5'; END;"
						+ " PROCEDURE d_out(c NUMBER, p OUT DATE) IS BEGIN p := d(c); END;"
						+ " PROCEDURE d_inout(p IN OUT DATE) IS BEGIN calls := calls + 1; p := p + 1; END;"
						+ " PROCEDURE ts_inout(p IN OUT TIMESTAMP) IS BEGIN calls := calls + 1; p := p + INTERVAL '1' DAY; END;"
						+ " FUNCTION d_in(p DATE) RETURN VARCHAR2 IS BEGIN calls := calls + 1;"
						+ " RETURN TO_CHAR(p, 'YYYY-MM-DD HH24:MI:SS'); END;"
						+ " FUNCTION obj(c NUMBER) RETURN ttx_t IS BEGIN RETURN ttx_t(d(c)); END;"
						+ " FUNCTION obj_in(p ttx_t) RETURN VARCHAR2 IS BEGIN RETURN d_in(p.d); END;"
						+ " FUNCTION rec_of(c NUMBER) RETURN rec IS r rec; BEGIN r.d := d(c); RETURN r; END;"
						+ " FUNCTION d_list(c NUMBER) RETURN ttx_d_list IS BEGIN RETURN ttx_d_list(d(c)); END;"
						+ " FUNCTION d_list_in(p ttx_d_list) RETURN VARCHAR2 IS BEGIN RETURN d_in(p(1)); END;"
						+ " FUNCTION ts_list(c NUMBER) RETURN ttx_ts_list IS BEGIN RETURN ttx_ts_list(ts(c)); END;"
						+ " FUNCTION tz_list_in(p ttx_tz_list) RETURN VARCHAR2 IS BEGIN calls := calls + 1;"
						+ " RETURN TO_CHAR(p(1)); END;"
						+ " FUNCTION ltz_list_in(p ttx_ltz_list) RETURN VARCHAR2 IS BEGIN calls := calls + 1;"
						+ " RETURN TO_CHAR(p(1)); END;"
						+ " FUNCTION cur(c NUMBER) RETURN SYS_REFCURSOR IS x SYS_REFCURSOR; BEGIN calls := calls + 1;"
						+ " OPEN x FOR SELECT ttx_pkg.d(c) d FROM dual; RETURN x; END;"
						+ " FUNCTION cur_ts(c NUMBER) RETURN SYS_REFCURSOR IS x SYS_REFCURSOR; BEGIN"
						+ " OPEN x FOR SELECT ttx_pkg.ts(c) d FROM dual; RETURN x; END; END;");
		original = TimeZone.getDefault();
		// a zone without a midnight on 2018-11-04, for every connection opened from now on
		TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
		NO_MIDNIGHT = java.sql.Date.valueOf("2018-11-04");
		one = newPool();
		one.setMaximumPoolSize(1);
	}

	@AfterAll
	static void drop() {
		one.close();
		TimeZone.setDefault(original);
		ddl("DROP PACKAGE ttx_pkg", "DROP TYPE ttx_t FORCE", "DROP TYPE ttx_d_list FORCE", "DROP TYPE ttx_ts_list FORCE",
				"DROP TYPE ttx_tz_list FORCE", "DROP TYPE ttx_ltz_list FORCE");
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				try {
					s.execute(sql);
				} catch (SQLException e) {
					if (!sql.startsWith("DROP")) {
						throw new IllegalStateException(sql, e);
					}
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static int calls() {
		try (Connection c = one.getConnection(); CallableStatement call = c.prepareCall("begin ? := ttx_pkg.calls; end;")) {
			call.registerOutParameter(1, java.sql.Types.INTEGER);
			call.execute();
			return call.getInt(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void refusedBeforeTheCall(SoftAssertions softly, String what, ThrowingCallable call,
			String... parts) {
		int before = calls();
		softly.assertThatThrownBy(call).as(what).isInstanceOf(PlsqlMappingException.class).hasMessageContainingAll(parts);
		softly.assertThat(calls()).as(what + ": the routine did not run").isEqualTo(before);
	}

	// --- LocalTime, OffsetTime, java.sql.Time: refused in every path -----------------------------------------------

	@Test
	@DisplayName("a time of day as a block's bind: refused before the call, not sent with a date the driver makes up")
	void a_time_of_day_bound_in_a_block() {
		TimeBlocks blocks = PlsqlPackages.create(TimeBlocks.class, one);
		SoftAssertions softly = new SoftAssertions();

		refusedBeforeTheCall(softly, "a LocalTime", () -> blocks.localTimeBind(LocalTime.of(13, 45, 7)),
				"parameter p is a LocalTime, which is not a type Penitent carries", "declare a converter");
		refusedBeforeTheCall(softly, "an OffsetTime", () -> blocks.offsetTimeBind(OffsetTime.of(13, 45, 7, 0,
				ZoneOffset.ofHours(-3))), "parameter p is an OffsetTime, which is not a type Penitent carries");
		refusedBeforeTheCall(softly, "a java.sql.Time", () -> blocks.sqlTimeBind(java.sql.Time.valueOf("13:45:07")),
				"parameter p is a Time, which is not a type Penitent carries");
		softly.assertAll();
	}

	@Test
	@DisplayName("a time of day as a block's :result: refused before the call, not read from the session's text after it")
	void a_time_of_day_as_a_blocks_result() {
		TimeBlocks blocks = PlsqlPackages.create(TimeBlocks.class, one);
		SoftAssertions softly = new SoftAssertions();

		refusedBeforeTheCall(softly, "a LocalTime", () -> blocks.localTimeResult(1),
				":result is a LocalTime, which is not a type Penitent carries");
		refusedBeforeTheCall(softly, "an OffsetTime", () -> blocks.offsetTimeResult(1),
				":result is an OffsetTime, which is not a type Penitent carries");
		refusedBeforeTheCall(softly, "a java.sql.Time", () -> blocks.sqlTimeResult(1),
				":result is a Time, which is not a type Penitent carries");
		softly.assertAll();
	}

	@Test
	@DisplayName("validate() refuses a block that binds or returns a time of day")
	void validate_refuses_the_blocks() {
		TimeBlocks blocks = PlsqlPackages.create(TimeBlocks.class, DATA_SOURCE);

		SoftAssertions softly = new SoftAssertions();
		softly.assertThatThrownBy(() -> PlsqlPackages.validate(blocks)).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> {
					for (java.lang.reflect.Method method : TimeBlocks.class.getDeclaredMethods()) {
						softly.assertThat(e.getMessage()).as(method.getName()).contains(method.getName() + "(");
					}
				});
		softly.assertAll();
	}

	@Test
	@DisplayName("a single-column cursor of a time of day: refused by the column's type, not read as a bean")
	void a_single_column_cursor_of_a_time_of_day() {
		TimeColumns columns = PlsqlPackages.create(TimeColumns.class, DATA_SOURCE);
		SoftAssertions softly = new SoftAssertions();

		softly.assertThatThrownBy(() -> columns.localTimes(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cursor column D is a DATE, and LocalTime is not a type Penitent carries")
				.hasMessageNotContaining("Available properties");
		softly.assertThatThrownBy(() -> columns.offsetTimes(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("OffsetTime is not a type Penitent carries");
		softly.assertThatThrownBy(() -> columns.sqlTimes(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Time is not a type Penitent carries");
		softly.assertAll();
	}

	// --- java.sql.Date: a scalar in every path, by its date ----------------------------------------------------------

	@Test
	@DisplayName("java.sql.Date read from a DATE in every path, by its date, the day without a midnight included")
	void a_sql_date_read_in_every_path() {
		SqlDates dates = PlsqlPackages.create(SqlDates.class, one);
		SqlDateBlocks blocks = PlsqlPackages.create(SqlDateBlocks.class, one);
		SoftAssertions softly = new SoftAssertions();

		for (int c : new int[] { 1, 2 }) {
			LocalDate expected = c == 1 ? LocalDate.of(2026, 11, 28) : LocalDate.of(2018, 11, 4);
			softly.assertThat(dayOf(() -> dates.ret(c))).as("a return value, case %d", c).isEqualTo(expected);
			softly.assertThat(dayOf(() -> {
				PlsqlOut<java.sql.Date> out = new PlsqlOut<>();
				dates.out(c, out);
				return out.get();
			})).as("an OUT, case %d", c).isEqualTo(expected);
			softly.assertThat(dayOf(() -> dates.attribute(c).d())).as("an attribute, case %d", c).isEqualTo(expected);
			softly.assertThat(dayOf(() -> dates.field(c).d())).as("a field, case %d", c).isEqualTo(expected);
			softly.assertThat(dayOf(() -> dates.elements(c).get(0))).as("an element, case %d", c).isEqualTo(expected);
			softly.assertThat(dayOf(() -> dates.column(c).get(0).d())).as("a cursor's column, case %d", c)
					.isEqualTo(expected);
			softly.assertThat(dayOf(() -> dates.singleColumn(c).get(0))).as("a single-column cursor, case %d", c)
					.isEqualTo(expected);
			softly.assertThat(dayOf(() -> blocks.result(c))).as("a block's :result, case %d", c).isEqualTo(expected);
		}
		softly.assertAll();
	}

	@Test
	@DisplayName("java.sql.Date sent to a DATE in every path, at midnight, not at 01:00 on a day without a midnight")
	void a_sql_date_sent_in_every_path() {
		SqlDates dates = PlsqlPackages.create(SqlDates.class, one);
		SqlDateBlocks blocks = PlsqlPackages.create(SqlDateBlocks.class, one);
		SoftAssertions softly = new SoftAssertions();

		softly.assertThat(dates.in(NO_MIDNIGHT)).as("a parameter").isEqualTo("2018-11-04 00:00:00");
		softly.assertThat(dates.attributeIn(new Row(NO_MIDNIGHT))).as("an attribute").isEqualTo("2018-11-04 00:00:00");
		softly.assertThat(dates.elementsIn(List.of(NO_MIDNIGHT))).as("an element").isEqualTo("2018-11-04 00:00:00");
		softly.assertThat(blocks.bind(NO_MIDNIGHT)).as("a block's bind").isEqualTo("2018-11-04 00:00:00");
		PlsqlOut<java.sql.Date> inOut = PlsqlOut.of(NO_MIDNIGHT);
		dates.inOut(inOut);
		softly.assertThat(inOut.get().toLocalDate()).as("an IN OUT").isEqualTo(LocalDate.of(2018, 11, 5));
		softly.assertAll();
	}

	@Test
	@DisplayName("java.sql.Date as an IN OUT TIMESTAMP: sent and read back, not the driver's ORA-17012")
	void a_sql_date_in_out_timestamp() {
		SqlDates dates = PlsqlPackages.create(SqlDates.class, one);

		PlsqlOut<java.sql.Date> inOut = PlsqlOut.of(NO_MIDNIGHT);
		dates.inOutTimestamp(inOut);

		assertThat(inOut.get().toLocalDate()).isEqualTo(LocalDate.of(2018, 11, 5));
	}

	@Test
	@DisplayName("java.sql.Date from a TIMESTAMP, in every path, as a LocalDate is")
	void a_sql_date_from_a_timestamp_as_a_local_date() {
		FromTimestamp from = PlsqlPackages.create(FromTimestamp.class, one);
		SoftAssertions softly = new SoftAssertions();

		softly.assertThat(outcome(() -> from.sqlDate(1))).as("a return value")
				.isEqualTo(outcome(() -> from.localDate(1)).replace("LocalDate", "Date"));
		softly.assertThat(outcome(() -> from.sqlDates(1).get(0))).as("an element")
				.isEqualTo(outcome(() -> from.localDates(1).get(0)).replace("LocalDate", "Date"));
		softly.assertThat(outcome(() -> from.sqlDateColumn(1).get(0))).as("a single-column cursor")
				.isEqualTo(outcome(() -> from.localDateColumn(1).get(0)).replace("LocalDate", "Date"));
		softly.assertAll();
	}

	@Test
	@DisplayName("every Java date type as an IN OUT DATE or TIMESTAMP: sent as the parameter's type, not ORA-17012")
	void every_date_type_in_out() {
		InOuts inOuts = PlsqlPackages.create(InOuts.class, one);
		java.time.LocalDateTime half = java.time.LocalDateTime.of(2026, 11, 28, 13, 45, 7, 500_000_000);
		SoftAssertions softly = new SoftAssertions();

		// a DATE keeps no fraction: truncated, as Oracle truncates it in an IN, 23:59:59.999 staying 23:59:59
		softly.assertThat(outcome(() -> {
			PlsqlOut<LocalDate> p = PlsqlOut.of(LocalDate.of(2026, 11, 28));
			inOuts.dateLocalDate(p);
			return p.get();
		})).as("DATE, LocalDate").isEqualTo("LocalDate 2026-11-29");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.time.LocalDateTime> p = PlsqlOut.of(half);
			inOuts.dateLocalDateTime(p);
			return p.get();
		})).as("DATE, LocalDateTime").isEqualTo("LocalDateTime 2026-11-29T13:45:07");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.sql.Timestamp> p = PlsqlOut.of(java.sql.Timestamp.valueOf(half));
			inOuts.dateTimestamp(p);
			return p.get().toLocalDateTime();
		})).as("DATE, Timestamp").isEqualTo("LocalDateTime 2026-11-29T13:45:07");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.util.Date> p = PlsqlOut.of(java.sql.Timestamp.valueOf(half));
			inOuts.dateUtilDate(p);
			return new java.sql.Timestamp(p.get().getTime()).toLocalDateTime();
		})).as("DATE, java.util.Date").isEqualTo("LocalDateTime 2026-11-29T13:45:07");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.sql.Date> p = PlsqlOut.of(NO_MIDNIGHT);
			inOuts.dateSqlDate(p);
			return p.get();
		})).as("DATE, java.sql.Date").isEqualTo("Date 2018-11-05");
		softly.assertThat(outcome(() -> {
			PlsqlOut<LocalDate> p = PlsqlOut.of(LocalDate.of(2026, 11, 28));
			inOuts.timestampLocalDate(p);
			return p.get();
		})).as("TIMESTAMP, LocalDate").isEqualTo("LocalDate 2026-11-29");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.time.LocalDateTime> p = PlsqlOut.of(half);
			inOuts.timestampLocalDateTime(p);
			return p.get();
		})).as("TIMESTAMP, LocalDateTime").isEqualTo("LocalDateTime 2026-11-29T13:45:07.500");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.sql.Timestamp> p = PlsqlOut.of(java.sql.Timestamp.valueOf(half));
			inOuts.timestampTimestamp(p);
			return p.get().toLocalDateTime();
		})).as("TIMESTAMP, Timestamp").isEqualTo("LocalDateTime 2026-11-29T13:45:07.500");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.util.Date> p = PlsqlOut.of(java.sql.Timestamp.valueOf(half));
			inOuts.timestampUtilDate(p);
			return new java.sql.Timestamp(p.get().getTime()).toLocalDateTime();
		})).as("TIMESTAMP, java.util.Date").isEqualTo("LocalDateTime 2026-11-29T13:45:07.500");
		softly.assertThat(outcome(() -> {
			PlsqlOut<java.sql.Date> p = PlsqlOut.of(NO_MIDNIGHT);
			inOuts.timestampSqlDate(p);
			return p.get();
		})).as("TIMESTAMP, java.sql.Date").isEqualTo("Date 2018-11-05");
		softly.assertAll();
	}

	// --- an element's time zone check, for the legacy types too ------------------------------------------------------

	@Test
	@DisplayName("java.util.Date, java.sql.Date and Timestamp elements to a time zone type: refused, as a parameter is")
	void an_elements_time_zone_check() {
		ElementsWithATimeZone elements = PlsqlPackages.create(ElementsWithATimeZone.class, one);
		SoftAssertions softly = new SoftAssertions();

		refusedBeforeTheCall(softly, "java.sql.Date", () -> elements.sqlDates(List.of(NO_MIDNIGHT)),
				"TIMESTAMP WITH TZ", "Date has no time zone");
		refusedBeforeTheCall(softly, "java.util.Date", () -> elements.utilDates(List.of(new java.util.Date())),
				"Date has no time zone");
		refusedBeforeTheCall(softly, "Timestamp", () -> elements.timestamps(List.of(new java.sql.Timestamp(0))),
				"Timestamp has no time zone");
		refusedBeforeTheCall(softly, "to a local time zone", () -> elements.localTimeZone(List.of(NO_MIDNIGHT)),
				"TIMESTAMP WITH LOCAL TZ", "Date has no time zone");
		softly.assertAll();
	}

	/** A java.sql.Date's day, as it is meant; or the failure, for the assertion to show. */
	private static Object dayOf(Supplier<java.sql.Date> read) {
		try {
			java.sql.Date date = read.get();
			return date == null ? null : date.toLocalDate();
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	/** What a read gives, a value's day or the refusal's kind, so that two types can be compared. */
	private static String outcome(Supplier<Object> read) {
		try {
			Object value = read.get();
			if (value instanceof java.sql.Date date) {
				return "Date " + date.toLocalDate();
			}
			return value == null ? "null" : value.getClass().getSimpleName() + " " + value;
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage().replaceAll("^\\w+\\([^)]*\\): ", "");
		}
	}
}
