package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * Every type that a value can be read from into a {@code String}, through every path, with the values at its edges
 * (#199): one text, whatever the path, the session and the JVM's zone. A date or a time is written in ISO 8601, its
 * time kept, a fraction when there is one, a zone's offset and region, and a local time zone's instant in UTC; an
 * interval as {@code Duration} and {@code Period} write it; a number as its plain digits.
 *
 * <p>The JVM runs in {@code America/New_York}, where {@code 2025-03-09 02:30:15} does not exist, the clocks jumping
 * from 2:00 to 3:00, so that a value read through the JVM's zone would move. Every case is read on a session in UTC
 * and on a Brazilian one in Tokyo.
 */
class ReadsAsTextTest extends OracleIntegrationTest {

	/** A type, how PL/SQL declares it, and its cases: the PL/SQL of each value, and the text it is read as. */
	record Kind(String name, String plsql, Map<String, String> cases) {
	}

	private static Map<String, String> cases(String... pairs) {
		Map<String, String> cases = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			cases.put(pairs[i], pairs[i + 1]);
		}
		return cases;
	}

	static final List<Kind> KINDS = List.of(
			new Kind("dte", "DATE", cases(
					"TO_DATE('2026-11-28 13:45:07', 'YYYY-MM-DD HH24:MI:SS')", "2026-11-28T13:45:07",
					"TO_DATE('2026-11-28 00:00:00', 'YYYY-MM-DD HH24:MI:SS')", "2026-11-28T00:00:00",
					"TO_DATE('0001-01-01', 'YYYY-MM-DD')", "0001-01-01T00:00:00",
					"TO_DATE('-0044-03-15', 'SYYYY-MM-DD')", "-0043-03-15T00:00:00",
					"TO_DATE('9999-12-31 23:59:59', 'YYYY-MM-DD HH24:MI:SS')", "9999-12-31T23:59:59",
					"TO_DATE('2025-03-09 02:30:15', 'YYYY-MM-DD HH24:MI:SS')", "2025-03-09T02:30:15")),
			new Kind("ts", "TIMESTAMP(9)", cases(
					"TIMESTAMP '2026-11-28 13:45:07'", "2026-11-28T13:45:07",
					"TIMESTAMP '2026-11-28 13:45:07.123456789'", "2026-11-28T13:45:07.123456789",
					"TIMESTAMP '2026-11-28 13:45:07.120'", "2026-11-28T13:45:07.12",
					"TIMESTAMP '2025-03-09 02:30:15.5'", "2025-03-09T02:30:15.5",
					"TO_TIMESTAMP('-0044-03-15 10:00:00', 'SYYYY-MM-DD HH24:MI:SS')", "-0043-03-15T10:00:00")),
			new Kind("tstz", "TIMESTAMP(9) WITH TIME ZONE", cases(
					"TIMESTAMP '2026-11-28 13:45:07 -03:00'", "2026-11-28T13:45:07-03:00",
					"TIMESTAMP '2026-11-28 13:45:07 +00:00'", "2026-11-28T13:45:07Z",
					"TIMESTAMP '2026-11-28 13:45:07 -03:30'", "2026-11-28T13:45:07-03:30",
					"TIMESTAMP '2026-11-28 13:45:07 +05:45'", "2026-11-28T13:45:07+05:45",
					"TIMESTAMP '2026-11-28 13:45:07.123456789 -03:00'", "2026-11-28T13:45:07.123456789-03:00",
					// in June, out of the daylight saving time Brazil kept until 2019, which an older time zone file
					// still has, as 12.2's
					"TIMESTAMP '2026-06-15 13:45:07 America/Sao_Paulo'", "2026-06-15T13:45:07-03:00[America/Sao_Paulo]",
					"TIMESTAMP '2018-01-15 13:45:07 America/Sao_Paulo'", "2018-01-15T13:45:07-02:00[America/Sao_Paulo]",
					"TIMESTAMP '2026-11-28 13:45:07 UTC'", "2026-11-28T13:45:07Z[UTC]")),
			new Kind("tsltz", "TIMESTAMP(9) WITH LOCAL TIME ZONE", cases(
					"TIMESTAMP '2026-11-28 16:45:07 +00:00'", "2026-11-28T16:45:07Z",
					"TIMESTAMP '2026-11-28 16:45:07.5 +00:00'", "2026-11-28T16:45:07.5Z",
					"TIMESTAMP '2026-11-28 00:00:00 +00:00'", "2026-11-28T00:00:00Z",
					"TIMESTAMP '2025-03-09 07:30:15 +00:00'", "2025-03-09T07:30:15Z")),
			new Kind("ds", "INTERVAL DAY(9) TO SECOND(9)", cases(
					"INTERVAL '+01 02:03:04.5' DAY TO SECOND", "PT26H3M4.5S",
					"INTERVAL '-01 02:03:04.5' DAY TO SECOND", "PT-26H-3M-4.5S",
					"INTERVAL '0 00:00:00' DAY TO SECOND", "PT0S",
					"TO_DSINTERVAL('0 00:00:00.123456789')", "PT0.123456789S",
					"TO_DSINTERVAL('999999 00:00:00')", "PT23999976H")),
			new Kind("ym", "INTERVAL YEAR(9) TO MONTH", cases(
					"INTERVAL '01-02' YEAR TO MONTH", "P1Y2M",
					"INTERVAL '-01-02' YEAR TO MONTH", "P-1Y-2M",
					"INTERVAL '0-0' YEAR TO MONTH", "P0D",
					"TO_YMINTERVAL('100-11')", "P100Y11M")),
			new Kind("num", "NUMBER", cases(
					"1.5", "1.5",
					"42", "42",
					"-0.25", "-0.25",
					"0.0000001", "0.0000001",
					"1E25", "10000000000000000000000000",
					"0", "0")),
			new Kind("bdbl", "BINARY_DOUBLE", cases(
					"1.5d", "1.5",
					"BINARY_DOUBLE_NAN", "NaN",
					"BINARY_DOUBLE_INFINITY", "Infinity",
					"1e300d", "1.0E300")));

	/** The case of {@code kind} at {@code index}, from 1. */
	private static String expected(Kind kind, int index) {
		return new ArrayList<>(kind.cases().values()).get(index - 1);
	}

	// one method per type and path; a case's index picks the value

	@PlsqlPackage("RAT_PKG")
	interface Returns {
		String dte(int pCase);

		String ts(int pCase);

		String tstz(int pCase);

		String tsltz(int pCase);

		String ds(int pCase);

		String ym(int pCase);

		String num(int pCase);

		String bdbl(int pCase);
	}

	@PlsqlPackage("RAT_PKG")
	interface Outs {
		void outDte(int pCase, PlsqlOut<String> pValue);

		void outTs(int pCase, PlsqlOut<String> pValue);

		void outTstz(int pCase, PlsqlOut<String> pValue);

		void outTsltz(int pCase, PlsqlOut<String> pValue);

		void outDs(int pCase, PlsqlOut<String> pValue);

		void outYm(int pCase, PlsqlOut<String> pValue);

		void outNum(int pCase, PlsqlOut<String> pValue);

		void outBdbl(int pCase, PlsqlOut<String> pValue);
	}

	/** RAT_T and RAT_PKG.REC: an attribute, a field, per type. */
	record All(String dte, String ts, String tstz, String tsltz, String ds, String ym, String num, String bdbl) {
	}

	@PlsqlPackage("RAT_PKG")
	interface Composites {
		All obj(int pCase);

		All rec(int pCase);

		List<String> collDte(int pCase);

		List<String> collTs(int pCase);

		List<String> collTstz(int pCase);

		List<String> collTsltz(int pCase);

		List<String> collDs(int pCase);

		List<String> collYm(int pCase);

		List<String> collNum(int pCase);

		List<String> collBdbl(int pCase);
	}

	interface Cursors {
		@PlsqlBlock("begin open :result for select rat_pkg.dte(:c) dte, rat_pkg.ts(:c) ts, rat_pkg.tstz(:c) tstz,"
				+ " rat_pkg.tsltz(:c) tsltz, rat_pkg.ds(:c) ds, rat_pkg.ym(:c) ym, rat_pkg.num(:c) num,"
				+ " rat_pkg.bdbl(:c) bdbl from dual; end;")
		List<All> row(int c);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := rat_pkg.dte(:c); end;")
		String dte(int c);

		@PlsqlBlock("begin :result := rat_pkg.ts(:c); end;")
		String ts(int c);

		@PlsqlBlock("begin :result := rat_pkg.tstz(:c); end;")
		String tstz(int c);

		@PlsqlBlock("begin :result := rat_pkg.tsltz(:c); end;")
		String tsltz(int c);

		@PlsqlBlock("begin :result := rat_pkg.ds(:c); end;")
		String ds(int c);

		@PlsqlBlock("begin :result := rat_pkg.ym(:c); end;")
		String ym(int c);

		@PlsqlBlock("begin :result := rat_pkg.num(:c); end;")
		String num(int c);

		@PlsqlBlock("begin :result := rat_pkg.bdbl(:c); end;")
		String bdbl(int c);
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

	private static TimeZone originalZone;

	@BeforeAll
	static void create() {
		originalZone = TimeZone.getDefault();
		drop();
		StringBuilder spec = new StringBuilder("CREATE PACKAGE rat_pkg AS");
		StringBuilder body = new StringBuilder("CREATE PACKAGE BODY rat_pkg AS");
		StringBuilder attrs = new StringBuilder();
		List<String> types = new ArrayList<>();
		for (Kind kind : KINDS) {
			types.add("CREATE TYPE rat_" + kind.name() + "_list AS TABLE OF " + kind.plsql());
			attrs.append(attrs.length() == 0 ? "" : ", ").append(kind.name()).append(' ').append(kind.plsql());
			spec.append(" SUBTYPE ").append(kind.name()).append("_t IS ").append(kind.plsql()).append(';')
					.append(" FUNCTION ").append(kind.name()).append("(p_case NUMBER) RETURN ").append(kind.name())
					.append("_t; PROCEDURE out_").append(kind.name()).append("(p_case NUMBER, p_value OUT ")
					.append(kind.name()).append("_t); FUNCTION coll_").append(kind.name())
					.append("(p_case NUMBER) RETURN rat_").append(kind.name()).append("_list;");
			// a CASE statement, as 11.2.0.2 XE gives a CASE expression of datetimes or intervals the default
			// precisions, 6 digits of fraction and 2 of leading precision, whatever its branches' (#536)
			StringBuilder cases = new StringBuilder("CASE p_case");
			int i = 1;
			for (String value : kind.cases().keySet()) {
				cases.append(" WHEN ").append(i++).append(" THEN v := ").append(value).append(';');
			}
			// NULL beyond the type's cases, as the cursor reads every type at once, with one case's index
			cases.append(" ELSE v := NULL; END CASE;");
			body.append(" FUNCTION ").append(kind.name()).append("(p_case NUMBER) RETURN ").append(kind.name())
					.append("_t IS v ").append(kind.name()).append("_t; BEGIN ").append(cases).append(" RETURN v; END;")
					.append(" PROCEDURE out_").append(kind.name()).append("(p_case NUMBER, p_value OUT ")
					.append(kind.name()).append("_t) IS BEGIN p_value := ").append(kind.name()).append("(p_case); END;")
					.append(" FUNCTION coll_").append(kind.name()).append("(p_case NUMBER) RETURN rat_").append(kind.name())
					.append("_list IS BEGIN RETURN rat_").append(kind.name()).append("_list(").append(kind.name())
					.append("(p_case)); END;");
		}
		// the object's attributes set one by one, as the record's fields: no CASE expression, as above (#536)
		StringBuilder objectOf = new StringBuilder();
		for (Kind kind : KINDS) {
			objectOf.append(" IF p_case <= ").append(kind.cases().size()).append(" THEN o.").append(kind.name())
					.append(" := ").append(kind.name()).append("(p_case); END IF;");
		}
		spec.append(" TYPE rat_rec IS RECORD (").append(attrs).append(");")
				.append(" FUNCTION obj(p_case NUMBER) RETURN rat_t; FUNCTION rec(p_case NUMBER) RETURN rat_rec; END;");
		body.append(" FUNCTION obj(p_case NUMBER) RETURN rat_t IS o rat_t := rat_t(")
				.append(String.join(", ", java.util.Collections.nCopies(KINDS.size(), "NULL"))).append("); BEGIN")
				.append(objectOf).append(" RETURN o; END;")
				.append(" FUNCTION rec(p_case NUMBER) RETURN rat_rec IS r rat_rec; BEGIN");
		for (Kind kind : KINDS) {
			body.append(" IF p_case <= ").append(kind.cases().size()).append(" THEN r.").append(kind.name())
					.append(" := ").append(kind.name()).append("(p_case); END IF;");
		}
		body.append(" RETURN r; END; END;");
		List<String> all = new ArrayList<>(types);
		all.add("CREATE TYPE rat_t AS OBJECT (" + attrs + ")");
		all.add(spec.toString());
		all.add(body.toString());
		ddl(all.toArray(new String[0]));
		requireCompiled();
		// the JVM in a zone where 2025-03-09 02:30:15 does not exist, for every connection opened from now on
		TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
	}

	/** Fails with the fixture's compilation errors, rather than tests reading an INVALID package. */
	private static void requireCompiled() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet rs = s.executeQuery("select name || ' ' || line || ': ' || text from user_errors"
						+ " where name like 'RAT%' order by name, sequence")) {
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
		if (originalZone != null) {
			TimeZone.setDefault(originalZone);
		}
		List<String> drops = new ArrayList<>(List.of("DROP PACKAGE rat_pkg", "DROP TYPE rat_t FORCE"));
		for (Kind kind : KINDS) {
			drops.add("DROP TYPE rat_" + kind.name() + "_list FORCE");
		}
		ddl(drops.toArray(new String[0]));
	}

	private static HikariDataSource pool(String initSql) {
		HikariConfig config = new HikariConfig();
		try (HikariDataSource template = newPool()) {
			config.setJdbcUrl(template.getJdbcUrl());
			config.setUsername(template.getUsername());
			config.setPassword(template.getPassword());
		}
		config.setMaximumPoolSize(2);
		config.setConnectionInitSql(initSql);
		return new HikariDataSource(config);
	}

	/** {@code read} of every case of every type, on a session in UTC and a Brazilian one in Tokyo. */
	private static void everyCase(String path, BiFunction<DataSource, Object[], String> read) {
		everyCase(path, read, (ds, c) -> expected((Kind) c[0], (int) c[1]));
	}

	/** As {@link #everyCase(String, BiFunction)}, each case against {@code expected}, read on the same session. */
	private static void everyCase(String path, BiFunction<DataSource, Object[], String> read,
			BiFunction<DataSource, Object[], String> expected) {
		SoftAssertions softly = new SoftAssertions();
		try (HikariDataSource utc = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' TIME_ZONE = 'UTC'");
				HikariDataSource brazil = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL'"
						+ " NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE' TIME_ZONE = 'Asia/Tokyo'")) {
			for (HikariDataSource ds : List.of(utc, brazil)) {
				String session = ds == utc ? "UTC" : "Brazil in Tokyo";
				for (Kind kind : KINDS) {
					for (int i = 1; i <= kind.cases().size(); i++) {
						String actual;
						try {
							actual = read.apply(ds, new Object[] { kind, i });
						} catch (RuntimeException e) {
							actual = "!" + e.getMessage();
						}
						softly.assertThat(actual).as(path + ", " + session + ", " + kind.plsql() + " "
								+ new ArrayList<>(kind.cases().keySet()).get(i - 1))
								.isEqualTo(expected.apply(ds, new Object[] { kind, i }));
					}
				}
			}
		}
		softly.assertAll();
	}

	private static String call(Object proxy, String method, int index) {
		try {
			return (String) proxy.getClass().getMethod(method, int.class).invoke(proxy, index);
		} catch (java.lang.reflect.InvocationTargetException e) {
			throw (RuntimeException) e.getCause();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String capitalized(String name) {
		return Character.toUpperCase(name.charAt(0)) + name.substring(1);
	}

	@Test
	@DisplayName("a return value read into a String")
	void return_value() {
		everyCase("return value", (ds, c) -> call(PlsqlPackages.create(Returns.class, ds), ((Kind) c[0]).name(),
				(int) c[1]));
	}

	@Test
	@DisplayName("an OUT read into a String")
	void out_parameter() {
		everyCase("OUT", (ds, c) -> {
			Outs outs = PlsqlPackages.create(Outs.class, ds);
			PlsqlOut<String> value = new PlsqlOut<>();
			try {
				Outs.class.getMethod("out" + capitalized(((Kind) c[0]).name()), int.class, PlsqlOut.class).invoke(outs,
						c[1], value);
			} catch (java.lang.reflect.InvocationTargetException e) {
				throw (RuntimeException) e.getCause();
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
			return value.get();
		});
	}

	private static String attribute(All all, String name) {
		try {
			return (String) All.class.getMethod(name).invoke(all);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("an OBJECT's attribute read into a String")
	void object_attribute() {
		everyCase("OBJECT attribute", (ds, c) -> attribute(PlsqlPackages.create(Composites.class, ds).obj((int) c[1]),
				((Kind) c[0]).name()));
	}

	@Test
	@DisplayName("a RECORD's field read into a String")
	void record_field() {
		everyCase("RECORD field", (ds, c) -> attribute(PlsqlPackages.create(Composites.class, ds).rec((int) c[1]),
				((Kind) c[0]).name()));
	}

	@Test
	@DisplayName("a collection's element read into a String")
	void collection_element() {
		everyCase("collection element", (ds, c) -> {
			Composites composites = PlsqlPackages.create(Composites.class, ds);
			try {
				@SuppressWarnings("unchecked")
				List<String> list = (List<String>) Composites.class
						.getMethod("coll" + capitalized(((Kind) c[0]).name()), int.class).invoke(composites, c[1]);
				return list.get(0);
			} catch (java.lang.reflect.InvocationTargetException e) {
				throw (RuntimeException) e.getCause();
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		});
	}

	@Test
	@DisplayName("a cursor's column read into a String")
	void cursor_column() {
		everyCase("cursor column", (ds, c) -> attribute(PlsqlPackages.create(Cursors.class, ds).row((int) c[1]).get(0),
				((Kind) c[0]).name()));
	}

	/**
	 * A block's bind has no type in the dictionary, so a String {@code :result} is bound as a VARCHAR2, and Oracle
	 * writes the value into it by the session's NLS settings (#199): Penitent hands over that text, the same as plain
	 * JDBC on the same session, in every case.
	 */
	@Test
	@DisplayName("a block's :result read into a String: Oracle's text, by the session, as plain JDBC reads it")
	void block_result() {
		everyCase("block result", (ds, c) -> call(PlsqlPackages.create(Blocks.class, ds), ((Kind) c[0]).name(),
				(int) c[1]), (ds, c) -> plainJdbc(ds, ((Kind) c[0]).name(), (int) c[1]));
	}

	/** What the docs show of it: the same value, another text on another session. */
	@Test
	@DisplayName("a block's :result read into a String differs by the session, as the docs show")
	void block_result_by_session() {
		try (HikariDataSource america = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' NLS_LANGUAGE = 'AMERICAN'");
				HikariDataSource brazil = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL'"
						+ " NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE'")) {
			Blocks inAmerica = PlsqlPackages.create(Blocks.class, america);
			Blocks inBrazil = PlsqlPackages.create(Blocks.class, brazil);
			// a DATE loses its time and its century
			assertThat(inAmerica.dte(1)).isEqualTo("28-NOV-26");
			assertThat(inBrazil.dte(1)).isEqualTo("28/11/26");
			// a number takes the session's decimal separator, without a leading zero
			assertThat(inAmerica.num(3)).isEqualTo("-.25");
			assertThat(inBrazil.num(3)).isEqualTo("-,25");
			// a BINARY_DOUBLE's own literals
			assertThat(inAmerica.bdbl(2)).isEqualTo("Nan");
			assertThat(inAmerica.bdbl(3)).isEqualTo("Inf");
			// an interval as Oracle writes it, in its full precision
			assertThat(inAmerica.ds(1)).isEqualTo("+000000001 02:03:04.500000000");
		}
	}

	private static String plainJdbc(DataSource ds, String function, int index) {
		try (Connection c = ds.getConnection();
				java.sql.CallableStatement call = c.prepareCall("begin ? := rat_pkg." + function + "(?); end;")) {
			call.registerOutParameter(1, java.sql.Types.VARCHAR);
			call.setInt(2, index);
			call.execute();
			return call.getString(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("the JVM's zone is the one the cases need")
	void jvm_zone() {
		assertThat(TimeZone.getDefault().getID()).isEqualTo("America/New_York");
	}
}
