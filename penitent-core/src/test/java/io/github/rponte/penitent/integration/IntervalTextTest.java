package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.sql.DataSource;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text sent to an {@code INTERVAL}, read in Java (#199, D3): Oracle's literal and ISO 8601, as Oracle reads them,
 * the same on every session; refused before the call, saying how to write it, what Oracle would refuse in the
 * session's language as the routine's error, and what it would lose without a word: days or a time in an
 * {@code INTERVAL YEAR TO MONTH}, a fraction beyond the type's precision. The precision is the target's own, from
 * the dictionary: {@code DAY(2) TO SECOND(6)} and {@code YEAR(2)} for a parameter declared without one.
 *
 * <p>Each accepted text is checked against what Oracle itself reads of it, through plain JDBC on the same session,
 * so that Penitent accepts no form Oracle would not, and reads none another way.
 */
class IntervalTextTest extends OracleIntegrationTest {

	@PlsqlPackage("ITX_PKG")
	interface Intervals {
		String ds(String p);

		String ds59(String p);

		String ym(String p);

		String ym4(String p);
	}

	/** ITX_T: a and c of the default precisions, b of DAY(5) TO SECOND(9), d of YEAR(4). */
	record Itx(String a, String b, String c, String d) {
	}

	/** ITX_PKG.REC. */
	record Rec(String a, String c) {
	}

	@PlsqlPackage("ITX_PKG")
	interface Composites {
		String obj(Itx p);

		String recOf(Rec p);

		/** ITX_DS_LIST, of INTERVAL DAY(3) TO SECOND(2). */
		String dsList(List<String> p);

		String ymList(List<String> p);
	}

	@BeforeAll
	static void create() {
		ddl("DROP PACKAGE itx_pkg", "DROP TYPE itx_t FORCE", "DROP TYPE itx_ds_list FORCE", "DROP TYPE itx_ym_list FORCE",
				"CREATE TYPE itx_t AS OBJECT (a INTERVAL DAY TO SECOND, b INTERVAL DAY(5) TO SECOND(9),"
						+ " c INTERVAL YEAR TO MONTH, d INTERVAL YEAR(4) TO MONTH)",
				"CREATE TYPE itx_ds_list AS TABLE OF INTERVAL DAY(3) TO SECOND(2)",
				"CREATE TYPE itx_ym_list AS TABLE OF INTERVAL YEAR TO MONTH",
				"CREATE PACKAGE itx_pkg AS SUBTYPE ds59_t IS INTERVAL DAY(5) TO SECOND(9);"
						+ " SUBTYPE ym4_t IS INTERVAL YEAR(4) TO MONTH;"
						+ " TYPE rec IS RECORD (a INTERVAL DAY TO SECOND, c INTERVAL YEAR TO MONTH);"
						+ " FUNCTION ds(p INTERVAL DAY TO SECOND) RETURN VARCHAR2; FUNCTION ds59(p ds59_t) RETURN VARCHAR2;"
						+ " FUNCTION ym(p INTERVAL YEAR TO MONTH) RETURN VARCHAR2; FUNCTION ym4(p ym4_t) RETURN VARCHAR2;"
						+ " FUNCTION obj(p itx_t) RETURN VARCHAR2; FUNCTION rec_of(p rec) RETURN VARCHAR2;"
						+ " FUNCTION ds_list(p itx_ds_list) RETURN VARCHAR2; FUNCTION ym_list(p itx_ym_list) RETURN VARCHAR2;"
						+ " PROCEDURE ds_inout(p IN OUT INTERVAL DAY TO SECOND);"
						+ " PROCEDURE ym_inout(p IN OUT INTERVAL YEAR TO MONTH);"
						+ " END;",
				"CREATE PACKAGE BODY itx_pkg AS"
						+ " FUNCTION ds(p INTERVAL DAY TO SECOND) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p); END;"
						+ " FUNCTION ds59(p ds59_t) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p); END;"
						+ " FUNCTION ym(p INTERVAL YEAR TO MONTH) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p); END;"
						+ " FUNCTION ym4(p ym4_t) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p); END;"
						+ " FUNCTION obj(p itx_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN TO_CHAR(p.a) || '|' || TO_CHAR(p.b) || '|' || TO_CHAR(p.c) || '|' || TO_CHAR(p.d); END;"
						+ " FUNCTION rec_of(p rec) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p.a) || '|' || TO_CHAR(p.c); END;"
						+ " FUNCTION ds_list(p itx_ds_list) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p(1)); END;"
						+ " FUNCTION ym_list(p itx_ym_list) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(p(1)); END;"
						+ " PROCEDURE ds_inout(p IN OUT INTERVAL DAY TO SECOND) IS BEGIN p := p + INTERVAL '1' SECOND; END;"
						+ " PROCEDURE ym_inout(p IN OUT INTERVAL YEAR TO MONTH) IS BEGIN p := p + INTERVAL '1' MONTH; END; END;");
	}

	@BeforeAll
	static void requireCompiled() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet rs = s.executeQuery("select name || ' ' || line || ': ' || text from user_errors"
						+ " where name like 'ITX%' order by name, sequence")) {
			StringBuilder errors = new StringBuilder();
			while (rs.next()) {
				errors.append('\n').append(rs.getString(1));
			}
			if (errors.length() > 0) {
				throw new IllegalStateException("the fixture did not compile:" + errors);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE itx_pkg", "DROP TYPE itx_t FORCE", "DROP TYPE itx_ds_list FORCE", "DROP TYPE itx_ym_list FORCE");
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

	private static HikariDataSource pool(String initSql) {
		HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(2);
		pool.setConnectionInitSql(initSql);
		return pool;
	}

	private static void onEverySession(Consumer<DataSource> check) {
		try (HikariDataSource america = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' NLS_LANGUAGE = 'AMERICAN'");
				HikariDataSource brazil = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL'"
						+ " NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE' TIME_ZONE = 'Asia/Tokyo'")) {
			check.accept(america);
			check.accept(brazil);
		}
	}

	/** What Oracle itself reads of {@code text}, sent as a VARCHAR2 to {@code function} through plain JDBC. */
	private static String oracleReads(DataSource ds, String function, String text) {
		try (Connection c = ds.getConnection();
				CallableStatement call = c.prepareCall("begin ? := itx_pkg." + function + "(?); end;")) {
			call.registerOutParameter(1, java.sql.Types.VARCHAR);
			call.setString(2, text);
			call.execute();
			return call.getString(1);
		} catch (SQLException e) {
			return "! " + e.getMessage().split("\n")[0];
		}
	}

	private static String outcome(Function<String, String> call, String text) {
		try {
			return call.apply(text);
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage();
		} catch (RuntimeException e) {
			return "! " + e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	private static Function<String, String> method(Intervals p, String function) {
		return switch (function) {
			case "ds" -> p::ds;
			case "ds59" -> p::ds59;
			case "ym" -> p::ym;
			case "ym4" -> p::ym4;
			default -> throw new IllegalArgumentException(function);
		};
	}

	/** Each text, accepted, as Oracle reads it through plain JDBC, and on every session the same. */
	private static void acceptedAsOracleReadsThem(String function, String... texts) {
		SoftAssertions softly = new SoftAssertions();
		onEverySession(ds -> {
			Intervals p = PlsqlPackages.create(Intervals.class, ds);
			for (String text : texts) {
				String oracle = oracleReads(ds, function, text);
				softly.assertThat(oracle).as("Oracle reads '%s' for %s", text, function).doesNotStartWith("!");
				softly.assertThat(outcome(method(p, function), text)).as("'%s' for %s", text, function).isEqualTo(oracle);
			}
		});
		softly.assertAll();
	}

	/** Each text, refused before the call with a message that names the parameter, the type and the text. */
	private static void refused(String function, String type, String why, String... texts) {
		SoftAssertions softly = new SoftAssertions();
		onEverySession(ds -> {
			Intervals p = PlsqlPackages.create(Intervals.class, ds);
			for (String text : texts) {
				softly.assertThat(outcome(method(p, function), text)).as("'%s' for %s", text, function)
						.startsWith("refused: " + function + "(String): P of PENITENT_IT_CORE.ITX_PKG."
								+ function.toUpperCase(java.util.Locale.ROOT)
								+ " is " + type + ", and '" + text + "'")
						.contains(why);
			}
		});
		softly.assertAll();
	}

	// --- accepted: what Oracle accepts, read as it reads it ----------------------------------------------------------

	@Test
	@DisplayName("an INTERVAL DAY TO SECOND from Oracle's literal and ISO 8601, as Oracle reads them")
	void day_to_second_accepted() {
		acceptedAsOracleReadsThem("ds", "+01 02:03:04.5", "1 2:3:4.5", "-01 02:03:04.5", "01 02:03:04", "001 02:03:04",
				" 1 02:03:04 ", "+ 1 02:03:04", "1  02:03:04", "1 02:03:04.123456", "1 02:03:04.123456000", "0 00:00:00",
				"99 23:59:59.999999", "P1DT2H3M4.5S", "PT26H", "PT90M", "PT100000S", "-P1D", "-PT0.5S", "P0D", "PT0.5S",
				"P1D", "P99DT23H59M59.999999S");
		acceptedAsOracleReadsThem("ds59", "99999 00:00:00.123456789", "P99999D", "PT1.123456789S");
	}

	@Test
	@DisplayName("an INTERVAL YEAR TO MONTH from Oracle's literal and ISO 8601, as Oracle reads them")
	void year_to_month_accepted() {
		acceptedAsOracleReadsThem("ym", "01-02", "1-2", "-01-02", "+01-02", "1-11", "001-02", " 01-02 ", "1 - 2",
				"99-11", "P1Y2M", "P14M", "-P1Y", "P0Y", "P1Y", "P1188M");
		acceptedAsOracleReadsThem("ym4", "9999-11", "P9999Y");
	}

	@Test
	@DisplayName("an empty text to an INTERVAL is NULL, as Oracle reads it")
	void empty_is_null() {
		onEverySession(ds -> {
			Intervals p = PlsqlPackages.create(Intervals.class, ds);
			assertThat(p.ds("")).isNull();
			assertThat(p.ym("")).isNull();
		});
	}

	// --- refused: what Oracle refuses, as the routine's error, in the session's language ----------------------------

	@Test
	@DisplayName("a text in neither of the forms is refused, saying how to write it")
	void neither_form_is_refused() {
		refused("ds", "an INTERVAL DAY(2) TO SECOND(6)", "write it as Oracle's literal, as +01 02:03:04.5, or in"
				+ " ISO 8601, as P1DT2H3M4.5S, or send a Duration", "02:03:04", "1 02", "1 02:03", "01 02:03:04,5",
				"1 02:03:04.", "P1DT2H3M4,5S", "P1W", "P1Y", "p1d", "1 day", "PT1.5H", "P1.5D", "PT-1H", "P-1D", "P",
				"PT", "P1DT", "abc", "   ", "\t1 02:03:04", "１ 02:03:04");
		refused("ym", "an INTERVAL YEAR(2) TO MONTH", "write it as Oracle's literal, as 01-02, or in ISO 8601, as"
				+ " P1Y2M, or send a Period", "01", "01/02", "1-", "+-1-2", "P1Y-2M", "P-1Y2M", "P1.5Y", "P1W", "abc");
	}

	@Test
	@DisplayName("a field of Oracle's literal beyond its range is refused, saying what the literal takes")
	void literal_field_out_of_range() {
		refused("ds", "an INTERVAL DAY(2) TO SECOND(6)", "Oracle's literal takes hours up to 23, minutes and seconds"
				+ " up to 59", "1 24:00:00", "1 23:60:00", "1 23:59:60");
		refused("ym", "an INTERVAL YEAR(2) TO MONTH", "Oracle's literal takes months up to 11", "01-12", "1-012");
	}

	@Test
	@DisplayName("more days or years than the type's precision holds is refused, naming the precision")
	void beyond_the_leading_precision() {
		refused("ds", "an INTERVAL DAY(2) TO SECOND(6)", "up to 99 days", "100 00:00:00", "P100D", "P99DT24H",
				"PT8640000S");
		refused("ds59", "an INTERVAL DAY(5) TO SECOND(9)", "up to 99999 days", "100000 00:00:00");
		refused("ym", "an INTERVAL YEAR(2) TO MONTH", "up to 99 years", "100-11", "P100Y", "P99Y12M", "P1200M");
		refused("ym4", "an INTERVAL YEAR(4) TO MONTH", "up to 9999 years", "10000-00");
	}

	// --- refused: what Oracle would lose without a word ---------------------------------------------------------

	@Test
	@DisplayName("a fraction beyond the type's precision is refused, rather than rounded")
	void fraction_beyond_the_precision() {
		refused("ds", "an INTERVAL DAY(2) TO SECOND(6)", "7 digits of a second's fraction, which Oracle would round,"
				+ " silently: send at most 6", "1 02:03:04.1234567", "P1DT2H3M4.1234567S");
		refused("ds", "an INTERVAL DAY(2) TO SECOND(6)", "9 digits", "1 02:03:04.123456789");
		refused("ds59", "an INTERVAL DAY(5) TO SECOND(9)", "10 digits", "1 00:00:00.1234567891");
	}

	@Test
	@DisplayName("days or a time in an INTERVAL YEAR TO MONTH are refused, rather than dropped")
	void days_in_a_year_to_month() {
		refused("ym", "an INTERVAL YEAR(2) TO MONTH", "which an INTERVAL YEAR TO MONTH does not hold, and Oracle would"
				+ " drop, silently", "P1Y2M3D", "P1Y2M3DT4H", "PT1H", "P1D");
	}

	@Test
	@DisplayName("what Oracle loses of those texts, measured, which the refusals keep from happening")
	void what_oracle_loses() {
		onEverySession(ds -> {
			assertThat(oracleReads(ds, "ym", "P1Y2M3D")).isEqualTo("+01-02");
			assertThat(oracleReads(ds, "ym", "PT1H")).isEqualTo("+00-00");
			assertThat(oracleReads(ds, "ds", "1 02:03:04.1234567")).isEqualTo("+01 02:03:04.123457");
		});
	}

	// --- every path: an attribute, a field, an element, by its own precision -------------------------------------

	@Test
	@DisplayName("an OBJECT's attributes, each by its own precision")
	void object_attributes() {
		onEverySession(ds -> {
			Composites p = PlsqlPackages.create(Composites.class, ds);
			assertThat(p.obj(new Itx("P1DT2H", "99999 00:00:00.123456789", "P1Y2M", "9999-11")))
					.isEqualTo("+01 02:00:00.000000|+99999 00:00:00.123456789|+01-02|+9999-11");
			assertThat(outcome(t -> p.obj(new Itx(t, null, null, null)), "P100D"))
					.startsWith("refused: obj(Itx): A of PENITENT_IT_CORE.ITX_T is an INTERVAL DAY(2) TO SECOND(6), and 'P100D'")
					.contains("up to 99 days");
			assertThat(outcome(t -> p.obj(new Itx(null, t, null, null)), "1 00:00:00.1234567891"))
					.startsWith("refused: obj(Itx): B of PENITENT_IT_CORE.ITX_T is an INTERVAL DAY(5) TO SECOND(9)");
			assertThat(outcome(t -> p.obj(new Itx(null, null, t, null)), "P1Y2M3D"))
					.startsWith("refused: obj(Itx): C of PENITENT_IT_CORE.ITX_T is an INTERVAL YEAR(2) TO MONTH, and 'P1Y2M3D'");
			assertThat(outcome(t -> p.obj(new Itx(null, null, null, t)), "10000-00"))
					.startsWith("refused: obj(Itx): D of PENITENT_IT_CORE.ITX_T is an INTERVAL YEAR(4) TO MONTH")
					.contains("up to 9999 years");
		});
	}

	@Test
	@DisplayName("a RECORD's fields")
	void record_fields() {
		onEverySession(ds -> {
			Composites p = PlsqlPackages.create(Composites.class, ds);
			assertThat(p.recOf(new Rec("-PT0.5S", "-01-02"))).isEqualTo("-00 00:00:00.500000|-01-02");
			assertThat(outcome(t -> p.recOf(new Rec(t, null)), "1 day"))
					.startsWith("refused: recOf(Rec): A of PENITENT_IT_CORE.ITX_PKG.REC is an INTERVAL DAY(2) TO SECOND(6), and '1 day'");
			assertThat(outcome(t -> p.recOf(new Rec(null, t)), "PT1H"))
					.startsWith("refused: recOf(Rec): C of PENITENT_IT_CORE.ITX_PKG.REC is an INTERVAL YEAR(2) TO MONTH, and 'PT1H'");
		});
	}

	@Test
	@DisplayName("a collection's elements, by the element type's precision")
	void collection_elements() {
		onEverySession(ds -> {
			Composites p = PlsqlPackages.create(Composites.class, ds);
			assertThat(p.dsList(List.of("999 00:00:00.12"))).isEqualTo("+999 00:00:00.12");
			assertThat(p.ymList(List.of("P14M"))).isEqualTo("+01-02");
			assertThat(outcome(t -> p.dsList(List.of(t)), "1 00:00:00.123"))
					.startsWith("refused: dsList(List): an element of PENITENT_IT_CORE.ITX_DS_LIST")
					.contains("is an INTERVAL DAY(3) TO SECOND(2), and '1 00:00:00.123' has 3 digits");
			assertThat(outcome(t -> p.dsList(List.of(t)), "1000 00:00:00")).contains("up to 999 days");
			assertThat(outcome(t -> p.ymList(List.of(t)), "P1D")).contains("does not hold");
		});
	}
}
