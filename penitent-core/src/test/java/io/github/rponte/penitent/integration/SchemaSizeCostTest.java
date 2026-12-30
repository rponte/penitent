package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;

/**
 * Describing a package, or stand-alone routines, costs the same whatever else their owner holds (#378). In a PDB, the
 * {@code ALL_ARGUMENTS} of a package by its owner and name read every object of the owner, and the whole of
 * {@code ARGUMENT$}, whenever Oracle's result cache did not hold the answer: about 7,800 buffer gets a package against a
 * dictionary of an ERP's size, where the test database's few hundred routines showed nothing. By the object's number,
 * as {@code NAME_RESOLVE} gives it, they read only the object's rows.
 *
 * <p>Measured in buffer gets, which do not vary with the machine, with the result cache flushed before each describe,
 * as a cold one, and on one connection, whose {@code session logical reads} an administrator reads.
 *
 * <p>Only where the administrator gathers the dictionary's statistics (#447). On the Autonomous Database, whose PDB
 * runs under the lockdown profile {@code DWCS}, the administrator may not ({@code ORA-20000}), nor size the shared pool
 * ({@code ORA-01031}), nor connect as {@code SYSDBA}. There, measured on 19c in the minutes after the database starts,
 * the describe's cursor was aged out and parsed again, about 2,000 buffer gets each time, and its own execution read up
 * to 936 blocks where it reads 20, with the same plan throughout: the measure, not the describe, grew. What the cost
 * guards is checked there by {@link #reads_by_object_number}, which no timing moves.
 */
@InstanceWide
class SchemaSizeCostTest extends OracleIntegrationTest {

	private static final String OWNER = "PENITENT_IT_CORE_SIZE";

	/** How many packages, and functions, are added to the owner between the two measures. */
	private static final int MORE = 300;

	@PlsqlPackage("SIZED_API")
	interface Sized {
		BigDecimal total(BigDecimal id, String customer);

		String status(BigDecimal id);
	}

	@PlsqlSchema
	interface Standalone {
		BigDecimal sizedFn(BigDecimal a, String b);
	}

	private static HikariDataSource pool;
	private static Connection measured;
	private static Connection admin;
	private static long sid;

	@BeforeAll
	static void owner() throws SQLException {
		createUser(OWNER, "CREATE SESSION, CREATE PROCEDURE");
		try (Connection owner = connectionAs(OWNER)) {
			execute(owner, """
					CREATE OR REPLACE PACKAGE sized_api AS
					  FUNCTION total(p_id NUMBER, p_customer VARCHAR2) RETURN NUMBER;
					  FUNCTION status(p_id NUMBER) RETURN VARCHAR2;
					END;""");
			execute(owner, "CREATE OR REPLACE FUNCTION sized_fn(p_a NUMBER, p_b VARCHAR2) RETURN NUMBER IS BEGIN"
					+ " RETURN p_a; END;");
		}
		pool = newPool(OWNER);
		measured = pool.getConnection();
		admin = adminConnection();
		try (Statement statement = measured.createStatement();
				ResultSet rs = statement.executeQuery("select sys_context('userenv', 'sid') from dual")) {
			rs.next();
			sid = rs.getLong(1);
		}
	}

	@AfterAll
	static void close() throws SQLException {
		if (measured != null) {
			measured.close();
		}
		if (admin != null) {
			admin.close();
		}
		if (pool != null) {
			pool.close();
		}
	}

	@Test
	@DisplayName("describing a package or stand-alone routines costs the same whatever else their owner holds")
	void cost_does_not_grow_with_the_schema() throws SQLException {
		assumeTrue(canFlushTheResultCache(), "needs an administrator who flushes the result cache and reads V$SESSTAT");
		assumeTrue(currentStatistics(), "needs an administrator who gathers the dictionary's statistics, which the"
				+ " Autonomous Database refuses: see reads_by_object_number (#447)");
		long packageBefore = coldGets(Sized.class);
		long standaloneBefore = coldGets(Standalone.class);

		try (Connection owner = connectionAs(OWNER)) {
			for (int p = 1; p <= MORE; p++) {
				execute(owner, "CREATE OR REPLACE PACKAGE more_" + p + " AS\n" + routines(p) + "END;");
				execute(owner, "CREATE OR REPLACE FUNCTION more_fn_" + p
						+ "(p_a NUMBER, p_b VARCHAR2, p_c DATE) RETURN NUMBER IS BEGIN RETURN p_a; END;");
			}
		}
		long packageAfter = coldGets(Sized.class);
		long standaloneAfter = coldGets(Standalone.class);

		assertThat(packageAfter).as("a package's describe, in buffer gets, before %d more packages: %d", MORE,
				packageBefore).isLessThanOrEqualTo(packageBefore + SLACK);
		assertThat(standaloneAfter).as("a stand-alone routine's describe, in buffer gets, before %d more: %d", MORE,
				standaloneBefore).isLessThanOrEqualTo(standaloneBefore + SLACK);
	}

	/**
	 * What may vary between two describes of the same routines: the blocks of an index one level deeper, a recursive
	 * query parsed again. Reading the owner's objects and {@code ARGUMENT$} costs hundreds more, for these packages.
	 */
	private static final long SLACK = 60;

	/** 25 routines of 6 parameters, as a package of an application has. */
	private static String routines(int p) {
		StringBuilder spec = new StringBuilder();
		for (int r = 1; r <= 25; r++) {
			spec.append("  PROCEDURE routine_").append(r)
					.append("(p_1 NUMBER, p_2 VARCHAR2, p_3 DATE, p_4 NUMBER, p_5 VARCHAR2, p_6 OUT NUMBER);\n");
		}
		return spec.toString();
	}

	/**
	 * The fewest buffer gets of validating {@code type} on a new proxy, of 3, with the result cache flushed before each,
	 * and the dictionary's statistics of the routines current.
	 */
	private static long coldGets(Class<?> type) throws SQLException {
		currentStatistics();
		DataSource one = singleConnection();
		long fewest = Long.MAX_VALUE;
		for (int run = 0; run < 3; run++) {
			Object proxy = PlsqlPackages.create(type, one);
			execute(admin, "BEGIN DBMS_RESULT_CACHE.FLUSH; END;");
			long before = logicalReads();
			PlsqlPackages.validate(proxy);
			fewest = Math.min(fewest, logicalReads() - before);
		}
		return fewest;
	}

	/**
	 * Gathers the optimizer's statistics of {@code PROCEDUREINFO$}, the table under {@code ALL_PROCEDURES}, as a
	 * database's automatic statistics collection keeps them, which Oracle tells not to disable, as it is "critical for
	 * the optimizer to generate optimal plans for queries against dictionary and user objects" (SQL Tuning Guide, 12.2).
	 * Penitent's 12.2 image holds those of a dictionary of 3 rows, gathered when it was built: there 12.2 reads
	 * {@code ALL_PROCEDURES} by an object's number with a full scan of the table, whose cost grows with every routine of
	 * the database, where with current statistics it reads the table's index by the number, at the same cost whatever
	 * the schema holds. Where the administrator may not gather them, as on the Autonomous Database, they are the
	 * database's own.
	 */
	private static boolean currentStatistics() {
		try {
			execute(admin, "BEGIN DBMS_STATS.GATHER_TABLE_STATS('SYS', 'PROCEDUREINFO$', no_invalidate => FALSE); END;");
			return true;
		} catch (SQLException e) {
			// left to the database's own collection
			return false;
		}
	}

	@Test
	@DisplayName("a package and stand-alone routines are described by their objects' numbers, on every database")
	void reads_by_object_number() throws SQLException {
		assumeTrue(canReadTheSharedPool(), "needs an administrator who reads V$SQL and V$SESSION");
		PlsqlPackages.validate(PlsqlPackages.create(Sized.class, singleConnection()));
		String packageDescribe = lastOfTheMeasuredSession();
		PlsqlPackages.validate(PlsqlPackages.create(Standalone.class, singleConnection()));
		String standaloneDescribe = lastOfTheMeasuredSession();

		// each describe, the measured session's last query, by the objects' numbers, which NAME_RESOLVE gave, and not
		// by the owner and the names, which read every object of the owner (#378). Found by the session, not by the
		// schema that parsed the cursor: the describe's text is the same for every schema, so Oracle shares one cursor
		// under the schema that parsed it first, which on the CI's long-lived Autonomous Database was another test's
		// (#647)
		for (String describe : java.util.List.of(packageDescribe, standaloneDescribe)) {
			assertThat(describe).as(() -> "the measured session's describe; the shared pool: " + sharedPoolDiagnosis())
					.startsWith("with versions")
					.contains("a.object_id in (");
		}
	}

	/** The text of the last query the measured session ran, whichever schema parsed its cursor. */
	private static String lastOfTheMeasuredSession() throws SQLException {
		try (PreparedStatement statement = admin.prepareStatement("""
				select q.sql_fulltext
				  from v$session s join v$sql q on q.sql_id = s.prev_sql_id and q.child_number = s.prev_child_number
				 where s.sid = ?""")) {
			statement.setLong(1, sid);
			try (ResultSet rs = statement.executeQuery()) {
				return rs.next() ? rs.getString(1) : "(none in V$SQL)";
			}
		}
	}

	/**
	 * Where the describes' queries went, when the measured session's last one is not the describe: who parsed the
	 * queries of that text, what the measured session ran last, and how much of the shared pool is free.
	 */
	private static String sharedPoolDiagnosis() {
		StringBuilder diagnosis = new StringBuilder();
		appendRows(diagnosis, "by parsing schema", """
				select parsing_schema_name, count(*), sum(executions), max(last_active_time)
				  from v$sql where sql_text like 'with versions%' group by parsing_schema_name""");
		appendRows(diagnosis, "last of the measured session", """
				select s.prev_sql_id, q.parsing_schema_name, substr(q.sql_text, 1, 60)
				  from v$session s left join v$sql q on q.sql_id = s.prev_sql_id and q.child_number = s.prev_child_number
				 where s.sid = """ + sid);
		appendRows(diagnosis, "free shared pool", """
				select round(bytes / 1048576) || ' MB of '
				       || (select round(sum(bytes) / 1048576) from v$sgastat where pool = 'shared pool') || ' MB'
				  from v$sgastat where pool = 'shared pool' and name = 'free memory'""");
		appendRows(diagnosis, "cursors in V$SQL", "select count(*) from v$sql");
		return diagnosis.toString();
	}

	private static void appendRows(StringBuilder diagnosis, String label, String sql) {
		diagnosis.append('[').append(label).append(':');
		try (Statement statement = admin.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
			int columns = rs.getMetaData().getColumnCount();
			while (rs.next()) {
				diagnosis.append(" (");
				for (int i = 1; i <= columns; i++) {
					diagnosis.append(i > 1 ? ", " : "").append(rs.getString(i));
				}
				diagnosis.append(')');
			}
		} catch (SQLException e) {
			diagnosis.append(" unreadable: ").append(e.getMessage());
		}
		diagnosis.append("] ");
	}

	private static boolean canReadTheSharedPool() {
		try (Statement statement = admin.createStatement();
				ResultSet rs = statement.executeQuery("select count(*) from v$sql where rownum = 1")) {
			return rs.next();
		} catch (SQLException e) {
			return false;
		}
	}

	private static boolean canFlushTheResultCache() {
		try {
			execute(admin, "BEGIN DBMS_RESULT_CACHE.FLUSH; END;");
			logicalReads();
			return true;
		} catch (SQLException e) {
			return false;
		}
	}

	private static long logicalReads() throws SQLException {
		try (PreparedStatement statement = admin.prepareStatement("""
				select s.value from v$sesstat s join v$statname n on n.statistic# = s.statistic#
				 where s.sid = ? and n.name = 'session logical reads'""")) {
			statement.setLong(1, sid);
			try (ResultSet rs = statement.executeQuery()) {
				if (!rs.next()) {
					throw new SQLException("no statistics for session " + sid);
				}
				return rs.getLong(1);
			}
		}
	}

	/** The measured connection, which a close does not close, so that every query is on the measured session. */
	private static DataSource singleConnection() {
		Connection unclosed = (Connection) java.lang.reflect.Proxy.newProxyInstance(
				SchemaSizeCostTest.class.getClassLoader(), new Class<?>[] { Connection.class }, (p, m, a) -> {
					if (m.getName().equals("close")) {
						return null;
					}
					try {
						return m.invoke(measured, a);
					} catch (java.lang.reflect.InvocationTargetException e) {
						throw e.getCause();
					}
				});
		return (DataSource) java.lang.reflect.Proxy.newProxyInstance(SchemaSizeCostTest.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (p, m, a) -> {
					if (m.getName().equals("getConnection")) {
						return unclosed;
					}
					throw new UnsupportedOperationException(m.getName());
				});
	}

	private static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}
}
