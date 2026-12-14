package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Locale;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * {@code verify} reads back a recorded argument as its type, by a conversion ({@code TO_DATE}, {@code TO_TIMESTAMP},
 * an interval's, {@code TO_BINARY_DOUBLE}), and the table of the calls holds every routine's calls of the test, each
 * argument as its own type wrote it (#472). Oracle promises no order for the conditions of a {@code WHERE}: by the
 * table's statistics, the optimizer may convert before it keeps the routine's calls, and so convert another routine's
 * argument, which raised {@code ORA-01840} on the 19c Autonomous Database, once. Each conversion is evaluated only on
 * the routine's own calls, in the test's edition, so the order the database takes does not matter.
 */
class VerifyBesideOtherRoutinesTest {

	@PlsqlPackage("FREIGHT_ARGS")
	interface Args {
		BigDecimal takesText(String pValue);

		BigDecimal takesDate(LocalDate pValue);

		BigDecimal takesTs(LocalDateTime pValue);

		BigDecimal takesTstz(OffsetDateTime pValue);

		BigDecimal takesTsltz(Instant pValue);

		BigDecimal takesDays(Duration pValue);

		BigDecimal takesMonths(Period pValue);

		BigDecimal takesDouble(Double pValue);
	}

	private static final LocalDate DAY = LocalDate.of(2026, 11, 24);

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

	@Test
	@DisplayName("a date, timestamps, intervals and a BINARY_DOUBLE are verified by value, with the calls of routines"
			+ " of other types in the same test")
	void each_conversion() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesText(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDate(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTs(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTstz(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTsltz(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDays(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesMonths(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDouble(any())).thenReturn(BigDecimal.ONE);
		OffsetDateTime departs = OffsetDateTime.of(2026, 11, 24, 10, 30, 0, 0, ZoneOffset.ofHours(-3));

		// each routine's argument, as the recording writes it, is no value of any other's type
		args.takesText("SP");
		args.takesDouble(24.9);
		args.takesDate(DAY);
		args.takesDate(null);
		args.takesTs(DAY.atTime(10, 30));
		args.takesTstz(departs);
		args.takesTsltz(departs.toInstant());
		args.takesDays(Duration.ofHours(-30).plusMillis(250));
		args.takesMonths(Period.of(1, 2, 0));

		verify(mock).takesDate(DAY);
		verify(mock).takesDate(isNull());
		verify(mock, never()).takesDate(DAY.plusDays(1));
		verify(mock).takesTs(DAY.atTime(10, 30));
		verify(mock).takesTstz(departs);
		verify(mock).takesTsltz(departs.toInstant());
		verify(mock).takesDays(Duration.ofHours(-30).plusMillis(250));
		verify(mock).takesMonths(Period.of(1, 2, 0));
		verify(mock).takesDouble(24.9);
		verify(mock, never()).takesDouble(isNull());
	}

	/** The SQL patch the test below puts on the verify's query, and drops. */
	private static final String PATCH = "PENITENT_472";

	@Test
	@DisplayName("a plan that converts before it keeps the routine's calls: a date is verified all the same")
	void conversion_first() throws SQLException {
		DataSource admin = TestDatabase.adminPool();
		assumeTrue(canPatch(admin), "needs an administrator who reads V$SQL, creates a SQL patch and sets statistics");
		Args mock = mocks.mock(Args.class);
		when(mock.takesText(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDate(any())).thenReturn(BigDecimal.ONE);
		args.takesText("SP");
		args.takesDate(DAY);
		// the verify's query, as the database has it
		verify(mock).takesDate(DAY);
		String query = verifyQuery(admin);

		String owner = OracleUnderTest.USER.toUpperCase(Locale.ROOT);
		boolean analyzed = analyzed(admin, owner);
		try {
			// what the measures of #472 found to put the conversion first, the same on 12.2 and 26ai: statistics by
			// which neither the edition nor the routine filters any call, and the binds' values not peeked, only on
			// this query, by a SQL patch. Setting the statistics also invalidates the query's cursor
			try (Connection connection = admin.getConnection();
					CallableStatement patch = connection.prepareCall("""
							DECLARE
							  name VARCHAR2(128);
							BEGIN
							  name := DBMS_SQLDIAG.CREATE_SQL_PATCH(sql_text => ?,
							    hint_text => q'{OPT_PARAM('_optim_peek_user_binds' 'false')}', name => ?);
							END;""")) {
				patch.setString(1, query);
				patch.setString(2, PATCH);
				patch.execute();
			}
			TestDatabase.execute(admin,
					"BEGIN DBMS_STATS.GATHER_TABLE_STATS('" + owner + "', 'PENITENT_MOCK_CALLS',"
							+ " method_opt => 'FOR ALL COLUMNS SIZE 1'); END;",
					"BEGIN DBMS_STATS.SET_COLUMN_STATS('" + owner + "', 'PENITENT_MOCK_CALLS', 'ROUTINE', distcnt => 1,"
							+ " density => 1, no_invalidate => FALSE); END;",
					"BEGIN DBMS_STATS.SET_COLUMN_STATS('" + owner + "', 'PENITENT_MOCK_CALLS', 'EDITION_NAME',"
							+ " distcnt => 1, density => 1, no_invalidate => FALSE); END;");

			verify(mock).takesDate(DAY);

			// that verify ran with the patch; and its plan, as EXPLAIN PLAN gives it with the patch, converts first: the
			// test proves the order it is about
			assertThat(patchedCursors(admin)).as("cursors of the verify's query that used the SQL patch").isPositive();
			assertThat(filterOfPatched(query)).as("the filter of the patched plan")
					.doesNotStartWith("(\"EDITION_NAME\"").doesNotStartWith("(\"ROUTINE\"")
					.doesNotStartWith("\"EDITION_NAME\"").doesNotStartWith("\"ROUTINE\"");
		} finally {
			TestDatabase.execute(admin,
					"BEGIN DBMS_SQLDIAG.DROP_SQL_PATCH('" + PATCH + "', ignore => TRUE); END;",
					"BEGIN DBMS_STATS.DELETE_TABLE_STATS('" + owner + "', 'PENITENT_MOCK_CALLS',"
							+ " no_invalidate => FALSE); END;");
			if (analyzed) {
				TestDatabase.execute(admin, "BEGIN DBMS_STATS.GATHER_TABLE_STATS('" + owner
						+ "', 'PENITENT_MOCK_CALLS', no_invalidate => FALSE); END;");
			}
		}
	}

	/** The text of the last verify's query of a date, from V$SQL: the one statement a SQL patch is put on. */
	private static String verifyQuery(DataSource admin) throws SQLException {
		try (Connection connection = admin.getConnection();
				PreparedStatement select = connection.prepareStatement("""
						SELECT sql_fulltext FROM v$sql
						 WHERE parsing_schema_name = ? AND sql_text LIKE 'SELECT COUNT(*) FROM PENITENT_MOCK_CALLS%'
						   AND sql_text LIKE '%TO_DATE(%'
						 ORDER BY last_active_time DESC FETCH FIRST 1 ROWS ONLY""")) {
			select.setString(1, OracleUnderTest.USER.toUpperCase(Locale.ROOT));
			try (ResultSet rs = select.executeQuery()) {
				assertThat(rs.next()).as("the verify's query in V$SQL").isTrue();
				return rs.getString(1);
			}
		}
	}

	/** How many cursors in V$SQL used the patch: the verify's own run, which a stable row of V$SQL tells. */
	private static int patchedCursors(DataSource admin) throws SQLException {
		try (Connection connection = admin.getConnection();
				PreparedStatement select = connection.prepareStatement("SELECT COUNT(*) FROM v$sql WHERE sql_patch = ?")) {
			select.setString(1, PATCH);
			try (ResultSet rs = select.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		}
	}

	/**
	 * The filter of the plan the patch gives {@code query}, from {@code EXPLAIN PLAN} in the test user's session, where
	 * the query was parsed, and whose note says the patch was used. Not from {@code V$SQL_PLAN}: the 19c Autonomous
	 * Database Free freed the plan of the verify's cursor within a few hundred milliseconds of its run, while
	 * {@code V$SQL} kept the cursor, and {@code DBMS_XPLAN.DISPLAY_CURSOR}, which reads the same, lost it as well
	 * (#485): on 30 runs there, 22 had lost it. The patch turns the binds' peeking off, so the optimizer plans the
	 * query as {@code EXPLAIN PLAN} does, without their values: on 12.2, 19c, 21c, 23ai and 26ai, its filter held the
	 * same conditions, in the same order, as {@code V$SQL_PLAN}'s, wherever that kept the plan, but for parentheses
	 * and, on 26ai, hints of the database's own.
	 */
	private static String filterOfPatched(String query) throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection();
				Statement statement = connection.createStatement()) {
			statement.execute("DELETE FROM plan_table WHERE statement_id = '" + PATCH + "'");
			statement.execute("EXPLAIN PLAN SET STATEMENT_ID = '" + PATCH + "' FOR " + query);
			try (ResultSet note = statement.executeQuery("SELECT plan_table_output FROM TABLE(DBMS_XPLAN.DISPLAY("
					+ "'PLAN_TABLE', '" + PATCH + "', 'BASIC NOTE'))")) {
				StringBuilder plan = new StringBuilder();
				while (note.next()) {
					plan.append(note.getString(1)).append('\n');
				}
				assertThat(plan.toString()).as("the plan's note").contains("SQL patch \"" + PATCH + "\" used");
			}
			try (ResultSet rs = statement.executeQuery("SELECT filter_predicates FROM plan_table"
					+ " WHERE statement_id = '" + PATCH + "' AND filter_predicates IS NOT NULL ORDER BY id")) {
				assertThat(rs.next()).as("a filter in the patched plan").isTrue();
				return rs.getString(1);
			} finally {
				statement.execute("DELETE FROM plan_table WHERE statement_id = '" + PATCH + "'");
			}
		}
	}

	private static boolean analyzed(DataSource admin, String owner) throws SQLException {
		try (Connection connection = admin.getConnection();
				PreparedStatement select = connection.prepareStatement(
						"SELECT last_analyzed FROM all_tables WHERE owner = ? AND table_name = 'PENITENT_MOCK_CALLS'")) {
			select.setString(1, owner);
			try (ResultSet rs = select.executeQuery()) {
				return rs.next() && rs.getTimestamp(1) != null;
			}
		}
	}

	/** Whether the administrator reads V$SQL and may create a SQL patch: the Autonomous Database may refuse either. */
	private static boolean canPatch(DataSource admin) {
		try (Connection connection = admin.getConnection(); Statement statement = connection.createStatement()) {
			statement.executeQuery("SELECT count(*) FROM v$sql_plan WHERE rownum = 1").close();
			statement.execute("""
					DECLARE
					  name VARCHAR2(128);
					BEGIN
					  name := DBMS_SQLDIAG.CREATE_SQL_PATCH(sql_text => 'SELECT 472 FROM dual',
					    hint_text => q'{OPT_PARAM('_optim_peek_user_binds' 'false')}', name => 'PENITENT_472_PROBE');
					  DBMS_SQLDIAG.DROP_SQL_PATCH('PENITENT_472_PROBE');
					END;""");
			return true;
		} catch (SQLException e) {
			return false;
		}
	}
}
