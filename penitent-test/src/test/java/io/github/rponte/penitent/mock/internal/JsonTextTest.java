package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.mock.TestDatabase;

/**
 * The JSON the library writes in PL/SQL (#343) is the text {@code JSON_ARRAY} writes from 19c on, byte for byte, for
 * each scalar type a call records, at its edges; and the same text under other NLS, since the mocked body runs in the
 * application's session. On 12.2 and 18c, which lack {@code RETURNING CLOB}, only the second runs: there, nothing is
 * compared with the database's own writing, which the library no longer uses.
 */
class JsonTextTest {

	/** A PL/SQL type, the type as {@code ALL_ARGUMENTS} names it, and values of it, as PL/SQL literals. */
	private record Case(String type, String dataType, List<String> values) {
	}

	private static final List<Case> CASES = List.of(
			new Case("VARCHAR2", "VARCHAR2", List.of("'a\"b\\c/d'",
					"UNISTR('\\00E7\\20AC\\D83D\\DE00\\0080\\009F\\00A0\\00AD\\FEFF\\200B\\2027\\2028\\2029\\202A')",
					"CHR(0) || CHR(1) || CHR(8) || CHR(9) || CHR(10) || CHR(11) || CHR(12) || CHR(13) || CHR(14) || CHR(27)"
							+ " || CHR(31) || CHR(32) || CHR(126) || CHR(127) || '<>&'''",
					"NULL", "'x  '", "RPAD('\\', 32767, '\"')")),
			new Case("CHAR", "CHAR", List.of("'ab  '")),
			new Case("CLOB", "CLOB", List.of("TO_CLOB(RPAD('x', 32767, 'x')) || TO_CLOB(RPAD('y', 32767, CHR(10))) || '\"\\'",
					"EMPTY_CLOB()", "NULL")),
			new Case("NUMBER", "NUMBER", List.of("0", "-0.5", "0.1", "1.5", "-7", "123456789012345678901234567890.123456789",
					"1E39", "1E40", "-1.25E39", "1.25E40", "1E-40", "1E-41", "1.25E-38", "1.25E-39",
					"-1.2345678901234567890123456789012345678E-3", "-1.2345678901234567890123456789012345678E-4",
					"1.2345678901234567890123456789012345678E38", "1E125", "-1E-130",
					"9.99999999999999999999999999999999999999E125", "NULL")),
			new Case("PLS_INTEGER", "PLS_INTEGER", List.of("-2147483648", "2147483647", "NULL")),
			new Case("BINARY_DOUBLE", "BINARY_DOUBLE", List.of("0.1D", "1E300D", "-4.9E-324D", "123456789.123456789D",
					"1E22D", "BINARY_DOUBLE_NAN", "BINARY_DOUBLE_INFINITY", "-BINARY_DOUBLE_INFINITY", "NULL")),
			new Case("BINARY_FLOAT", "BINARY_FLOAT", List.of("0.1F", "3.4E38F", "1E14F", "BINARY_FLOAT_NAN",
					"-BINARY_FLOAT_INFINITY", "NULL")),
			new Case("DATE", "DATE", List.of("DATE '2026-11-18'", "TO_DATE('2026-11-18 08:09:10', 'YYYY-MM-DD HH24:MI:SS')",
					"TO_DATE('-0100-01-01', 'SYYYY-MM-DD')", "TO_DATE('-4712-01-01', 'SYYYY-MM-DD')", "DATE '9999-12-31'",
					"DATE '0001-01-01'", "NULL")),
			new Case("TIMESTAMP", "TIMESTAMP", List.of("TIMESTAMP '2026-11-18 08:09:10'",
					"TIMESTAMP '2026-11-18 08:09:10.5'", "TIMESTAMP '2026-11-18 08:09:10.123456'",
					"TO_TIMESTAMP('2026-11-18 08:09:10.123456789', 'YYYY-MM-DD HH24:MI:SS.FF9')",
					"TO_TIMESTAMP('-0100-01-01 00:00:00.25', 'SYYYY-MM-DD HH24:MI:SS.FF')",
					"TIMESTAMP '9999-12-31 23:59:59.999999'", "NULL")),
			new Case("TIMESTAMP_UNCONSTRAINED", "TIMESTAMP", List.of(
					"TO_TIMESTAMP('2026-11-18 08:09:10.123456789', 'YYYY-MM-DD HH24:MI:SS.FF9')",
					"TO_TIMESTAMP('2026-11-18 08:09:10.120000000', 'YYYY-MM-DD HH24:MI:SS.FF9')")),
			new Case("TIMESTAMP WITH TIME ZONE", "TIMESTAMP WITH TIME ZONE", List.of(
					"TIMESTAMP '2026-11-18 08:09:10 -03:00'",
					"TO_TIMESTAMP_TZ('2026-11-18 08:09:10.123456789 -00:30', 'YYYY-MM-DD HH24:MI:SS.FF9 TZH:TZM')",
					"TIMESTAMP '2026-11-18 08:09:10.5 +05:45'", "TIMESTAMP '2026-11-18 08:09:10 UTC'",
					"TIMESTAMP '2026-11-18 08:09:10 Europe/London'", "TIMESTAMP '2026-07-18 08:09:10 America/Sao_Paulo'",
					"TIMESTAMP '2026-07-18 08:09:10 Asia/Kolkata'",
					"TIMESTAMP '2026-11-18 08:09:10 +14:00'",
					"TO_TIMESTAMP_TZ('-0100-01-01 00:00:00 -03:00', 'SYYYY-MM-DD HH24:MI:SS TZH:TZM')", "NULL")),
			new Case("TIMESTAMP WITH LOCAL TIME ZONE", "TIMESTAMP WITH LOCAL TIME ZONE", List.of(
					"TIMESTAMP '2026-11-18 08:09:10 -03:00'", "TIMESTAMP '2026-11-18 08:09:10.123456 +09:00'", "NULL")),
			new Case("INTERVAL DAY TO SECOND", "INTERVAL DAY TO SECOND", List.of("INTERVAL '1 02:03:04.5' DAY TO SECOND",
					"INTERVAL '-1 02:03:04' DAY TO SECOND", "INTERVAL '0 00:00:00' DAY TO SECOND",
					"INTERVAL '0 00:00:00.5' DAY TO SECOND", "INTERVAL '0 00:00:01' DAY TO SECOND",
					"INTERVAL '0 01:00:00' DAY TO SECOND", "INTERVAL '2 00:00:00' DAY TO SECOND",
					"INTERVAL '0 00:59:00' DAY TO SECOND", "INTERVAL '-0 00:00:00.000001' DAY TO SECOND",
					"INTERVAL '-99 23:59:59.999999' DAY TO SECOND", "NULL")),
			new Case("DSINTERVAL_UNCONSTRAINED", "INTERVAL DAY TO SECOND", List.of(
					"TO_DSINTERVAL('-123456789 01:02:03.123456789')", "TO_DSINTERVAL('0 00:00:00.000000001')",
					"TO_DSINTERVAL('999999999 23:59:59.999999999')")),
			new Case("INTERVAL YEAR TO MONTH", "INTERVAL YEAR TO MONTH", List.of("INTERVAL '1-2' YEAR TO MONTH",
					"INTERVAL '-0-3' YEAR TO MONTH", "INTERVAL '0-0' YEAR TO MONTH", "INTERVAL '5-0' YEAR TO MONTH",
					"INTERVAL '-99-11' YEAR TO MONTH", "NULL")),
			new Case("YMINTERVAL_UNCONSTRAINED", "INTERVAL YEAR TO MONTH", List.of("TO_YMINTERVAL('-123456789-11')")),
			new Case("RAW", "RAW", List.of("HEXTORAW('00FF10')", "UTL_RAW.COPIES(HEXTORAW('AB'), 16000)", "NULL")),
			new Case("BLOB", "BLOB", List.of("TO_BLOB(HEXTORAW('00FF'))", "NULL")),
			new Case("LONG", "LONG", List.of("'it''s \"long\"'")));

	@Test
	@DisplayName("each scalar is written as JSON_ARRAY writes it from 23ai on, byte for byte; on 19c and 21c, but for"
			+ " what JSON_ARRAY writes otherwise there")
	void as_json_array_writes_it() throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection()) {
			int major = connection.getMetaData().getDatabaseMajorVersion();
			assumeTrue(major >= 19,
					"JSON_ARRAY's RETURNING CLOB, which this compares with, exists from 18c on, and writes so from 19c on");
			List<String> different = new ArrayList<>();
			for (Case each : CASES) {
				List<String[]> pairs;
				try {
					pairs = written(connection, each, true);
				} catch (SQLException e) {
					if (major < 21 && String.valueOf(e.getMessage()).contains("ORA-40654")) {
						// 19c's JSON_ARRAY takes no PL/SQL type, as PLS_INTEGER, in SQL: nothing to compare with
						continue;
					}
					throw e;
				}
				for (String[] written : pairs) {
					if (!written[0].equals(written[1]) && !(major < 23 && writtenOtherwise(each, written[0], written[1]))) {
						different.add(each.type() + " mine=" + written[0] + " database=" + written[1]);
					}
				}
			}
			assertThat(different).isEmpty();
		}
	}

	/**
	 * Measured on 19c and 21c, where {@code JSON_ARRAY} writes {@code U+2028} and {@code U+2029} as themselves, and on
	 * 21c, where it writes a time zone named by its region as UTC, the same instant; the library writes them as from
	 * 23ai on, the same on every version.
	 */
	private static boolean writtenOtherwise(Case each, String mine, String database) {
		if (mine.equals(database.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029"))) {
			return true;
		}
		if (!each.type().equals("TIMESTAMP WITH TIME ZONE") || !database.endsWith("Z\"]")) {
			return false;
		}
		OffsetDateTime mineAt = OffsetDateTime.parse(mine.substring(2, mine.length() - 2));
		OffsetDateTime databaseAt = OffsetDateTime.parse(database.substring(2, database.length() - 2));
		return mineAt.isEqual(databaseAt);
	}

	/** A value, as a SQL expression, and the very text the library writes for it, on every version. */
	private record Fixed(String type, String value, String json) {
	}

	/** What {@code JSON_ARRAY} writes otherwise from one version to another, or takes not at all. */
	private static final List<Fixed> FIXED = List.of(
			// as themselves by JSON_ARRAY on 19c and 21c, escaped from 23ai on
			new Fixed("VARCHAR2", "TO_CHAR(UNISTR('a\\2028b\\2029c'))", "[\"a\\u2028b\\u2029c\"]"),
			// which 19c's JSON_ARRAY takes not in SQL
			new Fixed("PLS_INTEGER", "-2147483648", "[-2147483648]"),
			// an offset given as such, which no time zone file takes part in
			new Fixed("TIMESTAMP WITH TIME ZONE", "TIMESTAMP '2026-07-18 08:09:10 -03:00'",
					"[\"2026-07-18T08:09:10.000000-03:00\"]"),
			// a region with no daylight saving time, whose offset no time zone file of this century changes, which
			// 21c's JSON_ARRAY writes as UTC
			new Fixed("TIMESTAMP WITH TIME ZONE", "TIMESTAMP '2026-07-18 08:09:10 Asia/Kolkata'",
					"[\"2026-07-18T08:09:10.000000+05:30\"]"));

	@TestFactory
	@DisplayName("what JSON_ARRAY writes otherwise from one version to another, the library writes the same on every"
			+ " one, 12.2 included")
	Stream<DynamicTest> the_same_on_every_version() {
		return FIXED.stream().map(each -> DynamicTest.dynamicTest(each.type() + " " + each.value(), () -> {
			try (Connection connection = TestDatabase.pool().getConnection()) {
				// skipped, and so reported, where the database's character set, as 12.2's WE8DEC, holds no such
				// character: the value is not there to write
				assumeTrue(!each.value().contains("UNISTR") || holds(connection, each.value()),
						"the database's character set does not hold the characters of " + each.value());
				String mine = written(connection, new Case(each.type(), each.type(), List.of(each.value())), false)
						.get(0)[0];
				assertThat(mine).isEqualTo(each.json());
			}
		}));
	}

	/** Whether the database's character set holds the text {@code value} builds by {@code UNISTR}, unchanged. */
	private static boolean holds(Connection connection, String value) throws SQLException {
		String unistr = value.substring(value.indexOf("UNISTR(") + "UNISTR(".length(), value.lastIndexOf(')') - 1);
		try (Statement statement = connection.createStatement();
				java.sql.ResultSet row = statement.executeQuery(
						"SELECT CASE WHEN ASCIISTR(" + value + ") = " + unistr + " THEN 1 ELSE 0 END FROM DUAL")) {
			row.next();
			return row.getInt(1) == 1;
		}
	}

	@Test
	@DisplayName("under other NLS, the same text; a year BC and a long RAW written whole; on every version")
	void the_same_under_other_nls() throws SQLException {
		List<Case> cases = new ArrayList<>(CASES);
		// which put into JSON kill the server process on 12.2 and 18c: written by the library, they do not reach it
		cases.add(new Case("DATE", "DATE", List.of("TO_DATE('-0050-06-01 10:11:12', 'SYYYY-MM-DD HH24:MI:SS')",
				"TO_DATE('-0001-12-31', 'SYYYY-MM-DD')")));
		cases.add(new Case("TIMESTAMP", "TIMESTAMP",
				List.of("TO_TIMESTAMP('-0099-01-01 00:00:00.5', 'SYYYY-MM-DD HH24:MI:SS.FF')")));
		cases.add(new Case("RAW", "RAW", List.of("UTL_RAW.COPIES(HEXTORAW('AB'), 32767)")));
		List<String> plain = new ArrayList<>();
		List<String> other = new ArrayList<>();
		try (Connection connection = TestDatabase.pool().getConnection()) {
			for (Case each : cases) {
				written(connection, each, false).forEach(written -> plain.add(written[0]));
			}
		}
		HikariDataSource pool = (HikariDataSource) TestDatabase.pool();
		Connection connection = pool.getConnection();
		try (Statement statement = connection.createStatement()) {
			statement.execute("ALTER SESSION SET NLS_LANGUAGE = 'GERMAN' NLS_TERRITORY = 'GERMANY'"
					+ " NLS_NUMERIC_CHARACTERS = ',.' NLS_DATE_FORMAT = 'DD.MM.RR'"
					+ " NLS_TIMESTAMP_FORMAT = 'DD.MM.RR HH24:MI:SSXFF' NLS_DATE_LANGUAGE = 'GERMAN'");
			for (Case each : cases) {
				written(connection, each, false).forEach(written -> other.add(written[0]));
			}
		} finally {
			// not back to the pool, with its session's NLS changed
			pool.evictConnection(connection);
		}
		assertThat(other).isEqualTo(plain);
		assertThat(plain).contains("[\"-0050-06-01T10:11:12\"]", "[\"-0001-12-31T00:00:00\"]",
				"[\"-0099-01-01T00:00:00.500000\"]", "[1.5]", "[\"P1DT2H3M4.500000S\"]",
				"[\"" + "AB".repeat(32_767) + "\"]");
	}

	/**
	 * Each value of {@code each} as the library writes it, in an array, and, when {@code database}, as
	 * {@code JSON_ARRAY} writes it, each passed as an argument of its type, as a mocked routine records it.
	 */
	private static List<String[]> written(Connection connection, Case each, boolean database) throws SQLException {
		JsonText.Writer writer = new JsonText.Writer();
		String mine = writer.scalar(each.dataType(), "p_value");
		StringBuilder block = new StringBuilder("DECLARE\n  l_out CLOB;\n").append(writer.declarations())
				.append("  PROCEDURE check_it(p_value ").append(each.type()).append(") IS\n    l_database CLOB;\n  BEGIN\n");
		if (database) {
			block.append("    SELECT JSON_ARRAY(p_value NULL ON NULL RETURNING CLOB) INTO l_database FROM DUAL;\n");
		}
		block.append("    l_out := l_out || '[' || ").append(mine)
				.append(" || ']' || CHR(30) || l_database || CHR(31);\n  END check_it;\nBEGIN\n");
		each.values().forEach(value -> block.append("  check_it(").append(value).append(");\n"));
		block.append("  ? := l_out;\nEND;");
		try (CallableStatement call = connection.prepareCall(block.toString())) {
			call.registerOutParameter(1, Types.CLOB);
			call.execute();
			List<String[]> written = new ArrayList<>();
			for (String one : call.getString(1).split("\u001F")) {
				String[] pair = one.split("\u001E", -1);
				written.add(new String[] { pair[0], pair[1] });
			}
			assertThat(written).as(each.type()).hasSize(each.values().size());
			return written;
		}
	}
}
