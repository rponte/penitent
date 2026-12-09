package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.SQLExceptionOverride;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlExecutionException;

/**
 * The examples of "Changing PL/SQL while the application runs": a type or a package body changed under a pool of
 * HikariCP, and the pool's own tools to recover, each with a pool of one connection, so that the next call shows
 * whether the connection was replaced.
 */
class DocsDeployingTest extends OracleIntegrationTest {

	// snippet: deploying/stale-type-eviction
	/** Evicts a connection whose driver keeps an object type a deploy has changed. */
	public static class StaleTypeEviction implements SQLExceptionOverride {

		public Override adjudicate(SQLException e) {
			// ORA-17049: the driver's old type; ORA-03101: the old type sent to the database
			return e.getErrorCode() == 17049 || e.getErrorCode() == 3101 ? Override.MUST_EVICT
					: Override.CONTINUE_EVICT;
		}
	}
	// end-snippet

	record Pair(BigDecimal a, BigDecimal b) {
	}

	/** Release 1, ready for EMAIL before the schema adds it. */
	interface Release1 {
		// snippet: deploying/evolve-step-1
		@PlsqlIgnoreAttributes(value = "EMAIL", writesNull = true)
		record Customer(Long id, String name) {
		}
		// end-snippet

		@PlsqlPackage("EVOLVE_PKG")
		interface Customers {
			Customer find();

			String save(Customer pCustomer);
		}
	}

	/** Release 2, which maps EMAIL, once the schema has it. */
	interface Release2 {
		// snippet: deploying/evolve-step-3
		record Customer(Long id, String name, String email) {
		}
		// end-snippet

		@PlsqlPackage("EVOLVE_PKG")
		interface Customers {
			Customer find();

			String save(Customer pCustomer);
		}
	}

	/** A release that no longer maps EMAIL, before the schema drops it. */
	interface Leaving {
		// snippet: deploying/evolve-drop-step-1
		@PlsqlIgnoreAttributes("EMAIL")
		record Customer(Long id, String name) {
		}
		// end-snippet

		@PlsqlPackage("EVOLVE_PKG")
		interface Customers {
			Customer find();
		}
	}

	private static final String EVOLVE_SPEC = "CREATE OR REPLACE PACKAGE evolve_pkg AS FUNCTION find RETURN evolve_t;"
			+ " FUNCTION save(p_customer evolve_t) RETURN VARCHAR2; END;";

	private static final String EVOLVE_BODY_WITHOUT = "CREATE OR REPLACE PACKAGE BODY evolve_pkg AS"
			+ " FUNCTION find RETURN evolve_t IS BEGIN RETURN evolve_t(1, 'Ana'); END;"
			+ " FUNCTION save(p_customer evolve_t) RETURN VARCHAR2 IS BEGIN RETURN p_customer.name; END; END;";

	private static final String EVOLVE_BODY_WITH = "CREATE OR REPLACE PACKAGE BODY evolve_pkg AS"
			+ " FUNCTION find RETURN evolve_t IS BEGIN RETURN evolve_t(1, 'Ana', 'ana@example.com'); END;"
			+ " FUNCTION save(p_customer evolve_t) RETURN VARCHAR2 IS"
			+ " BEGIN RETURN p_customer.name || '/' || NVL(p_customer.email, 'NULL'); END; END;";

	record Triple(BigDecimal a, BigDecimal b, BigDecimal c) {
	}

	@PlsqlPackage("DEPLOY_PAIRS")
	interface Pairs {
		Pair echo(Pair value);
	}

	@PlsqlPackage("DEPLOY_PAIRS")
	interface Triples {
		Triple echo(Triple value);
	}

	@PlsqlPackage("DEPLOY_COUNTER")
	interface Counter {
		BigDecimal next();
	}

	private static final Pair PAIR = new Pair(BigDecimal.ONE, BigDecimal.TEN);
	private static final Triple TRIPLE = new Triple(BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO);

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** An object type of two attributes, and a package that echoes it. */
	private static void pairType() {
		ddl("BEGIN EXECUTE IMMEDIATE 'DROP PACKAGE deploy_pairs'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"BEGIN EXECUTE IMMEDIATE 'DROP TYPE deploy_pair_t FORCE'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"CREATE TYPE deploy_pair_t AS OBJECT (a NUMBER, b NUMBER)",
				"CREATE PACKAGE deploy_pairs AS FUNCTION echo(p_value deploy_pair_t) RETURN deploy_pair_t;"
						+ " END deploy_pairs;",
				"CREATE PACKAGE BODY deploy_pairs AS FUNCTION echo(p_value deploy_pair_t) RETURN deploy_pair_t IS"
						+ " BEGIN RETURN p_value; END; END deploy_pairs;");
	}

	private static void counter(int start) {
		ddl("CREATE OR REPLACE PACKAGE deploy_counter AS FUNCTION next RETURN NUMBER; END deploy_counter;",
				"CREATE OR REPLACE PACKAGE BODY deploy_counter AS g_count NUMBER := " + start + ";"
						+ " FUNCTION next RETURN NUMBER IS BEGIN g_count := g_count + 1; RETURN g_count; END;"
						+ " END deploy_counter;");
	}

	/** Runs {@code call}, whether it works or fails. */
	private static void attempt(Runnable call) {
		try {
			call.run();
		} catch (PlsqlExecutionException e) {
			// either way: see soft_evict
		}
	}

	private static HikariDataSource pool(HikariConfig config) {
		try (HikariDataSource template = newPool()) {
			config.setJdbcUrl(template.getJdbcUrl());
			config.setUsername(template.getUsername());
			config.setPassword(template.getPassword());
		}
		config.setMaximumPoolSize(1);
		return new HikariDataSource(config);
	}

	/** The calls on one connection, which the library's close() leaves open: one transaction, as Spring would hold. */
	private static javax.sql.DataSource transactionOn(Connection connection) {
		Connection kept = (Connection) java.lang.reflect.Proxy.newProxyInstance(DocsDeployingTest.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> {
					if (method.getName().equals("close")) {
						return null;
					}
					try {
						return method.invoke(connection, args);
					} catch (java.lang.reflect.InvocationTargetException e) {
						throw e.getCause();
					}
				});
		return (javax.sql.DataSource) java.lang.reflect.Proxy.newProxyInstance(DocsDeployingTest.class.getClassLoader(),
				new Class<?>[] { javax.sql.DataSource.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getConnection" -> kept;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> null;
				});
	}

	@Test
	@DisplayName("a type changed: the driver keeps the old one, until StaleTypeEviction replaces the connection")
	void stale_type_eviction() {
		pairType();
		HikariConfig config = new HikariConfig();
		// snippet: deploying/exception-override
		config.setExceptionOverride(new StaleTypeEviction());
		// end-snippet
		try (HikariDataSource hikari = pool(config)) {
			assertThat(PlsqlPackages.create(Pairs.class, hikari).echo(PAIR)).isEqualTo(PAIR);
			ddl("ALTER TYPE deploy_pair_t ADD ATTRIBUTE (c NUMBER) CASCADE");

			assertThatThrownBy(() -> PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE))
					.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(17049));
			assertThat(PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE)).isEqualTo(TRIPLE);
		}
	}

	@Test
	@DisplayName("a type changed, without an override: the connection keeps the old type, until it is evicted")
	void soft_evict() {
		pairType();
		try (HikariDataSource hikari = pool(new HikariConfig())) {
			PlsqlPackages.create(Pairs.class, hikari).echo(PAIR);
			ddl("ALTER TYPE deploy_pair_t ADD ATTRIBUTE (c NUMBER) CASCADE");
			assertThatThrownBy(() -> PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE))
					.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(17049));
			if (DATABASE_MAJOR_VERSION >= 21) {
				assertThatThrownBy(() -> PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE))
						.as("HikariCP keeps the connection by itself").isInstanceOf(PlsqlExecutionException.class);
			} else {
				// On 19c, DBMS_UTILITY.NAME_RESOLVE, which a new proxy's describe calls on the connection (#174), was
				// measured to make the session drop the old type: the next call may work. Not something Oracle
				// documents, nor that the library relies on: the advice stays to replace the connections.
				attempt(() -> PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE));
			}

			// snippet: deploying/soft-evict
			hikari.getHikariPoolMXBean().softEvictConnections();
			// end-snippet

			assertThat(PlsqlPackages.create(Triples.class, hikari).echo(TRIPLE)).isEqualTo(TRIPLE);
		}
	}

	@Test
	@DisplayName("a body with state recompiled: ORA-04068 once on the connection, and then the new body")
	void package_state_discarded() {
		counter(0);
		try (HikariDataSource hikari = pool(new HikariConfig())) {
			Counter counter = PlsqlPackages.create(Counter.class, hikari);
			assertThat(counter.next()).isEqualByComparingTo("1");
			counter(100);

			assertThatThrownBy(counter::next)
					.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(4068));
			assertThat(counter.next()).isEqualByComparingTo("101");
		}
	}

	/**
	 * The release update of a database of release 23, as 26 for {@code 23.26.3} (Oracle AI Database 26ai) and 9 for
	 * {@code 23.9} (Oracle Database 23ai), from the version the driver reports: {@code DBMS_DB_VERSION.VERSION} is 23 on
	 * both.
	 */
	private static int releaseUpdate() throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection()) {
			String version = c.getMetaData().getDatabaseProductVersion();
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("Version \\d+\\.(\\d+)").matcher(version);
			if (!m.find()) {
				throw new IllegalStateException("no release update in the database's version: " + version);
			}
			return Integer.parseInt(m.group(1));
		}
	}

	/**
	 * Whether the database is an Autonomous Database, which names its workload, as {@code OLTP}; others name none, and
	 * 12.2 knows no such parameter ({@code ORA-02003}).
	 */
	private static boolean autonomousDatabase() throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				ResultSet rows = s.executeQuery("SELECT SYS_CONTEXT('USERENV', 'CLOUD_SERVICE') FROM DUAL")) {
			rows.next();
			return rows.getString(1) != null;
		} catch (SQLException e) {
			if (e.getErrorCode() == 2003) {
				return false;
			}
			throw e;
		}
	}

	/** The audit session id of the pool's connection, which, unlike the SID, no later session takes again. */
	private static String sessionOf(HikariDataSource hikari) throws SQLException {
		try (Connection c = hikari.getConnection(); Statement s = c.createStatement();
				ResultSet rows = s.executeQuery("SELECT SYS_CONTEXT('USERENV', 'SESSIONID') FROM DUAL")) {
			rows.next();
			return rows.getString(1);
		}
	}

	/**
	 * With {@code SESSION_EXIT_ON_PACKAGE_STATE_ERROR}, Oracle 26ai (23.26) fails the call with {@code ORA-00028}, which
	 * HikariCP takes as a broken connection there and then. Oracle 23ai (23.9) fails it with {@code ORA-04068}, as
	 * without the setting, and ends the session all the same: HikariCP finds out when it rolls back as the connection
	 * is closed, evicts it and throws that error from {@code close()}: a {@link java.sql.SQLRecoverableException}, the
	 * driver's lost connection, whose code depends on how the driver finds the socket closed, {@code ORA-03113} on a
	 * Mac's Docker and {@code ORA-17410} on GitHub's runners, so the test does not fix it. Either way the session is
	 * replaced and the transaction undone (#258). The Autonomous Database refuses the setting: see
	 * {@link #session_exit_refused_on_the_autonomous_database()}.
	 */
	@Test
	@DisplayName("SESSION_EXIT_ON_PACKAGE_STATE_ERROR: the session ends, the whole transaction is undone, and the pool"
			+ " replaces the connection")
	void session_exit() throws SQLException {
		assumeFalse(autonomousDatabase(), "the Autonomous Database refuses the setting");
		assumeTrue(DATABASE_MAJOR_VERSION >= 23, "measured on 23ai and 26ai; 19c needs RU 19.23 and the privilege");
		boolean terminatedAtTheCall = releaseUpdate() >= 26;
		ddl("BEGIN EXECUTE IMMEDIATE 'DROP TABLE deploy_log'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"CREATE TABLE deploy_log (id NUMBER)");
		counter(0);
		HikariConfig config = new HikariConfig();
		// snippet: deploying/session-exit
		config.setConnectionInitSql("ALTER SESSION SET SESSION_EXIT_ON_PACKAGE_STATE_ERROR = TRUE");
		// end-snippet
		try (HikariDataSource hikari = pool(config)) {
			assertThat(PlsqlPackages.create(Counter.class, hikari).next()).isEqualByComparingTo("1");
			String before = sessionOf(hikari);
			counter(100);

			Connection connection = hikari.getConnection();
			connection.setAutoCommit(false);
			try (Statement statement = connection.createStatement()) {
				statement.execute("INSERT INTO deploy_log VALUES (1)");
			}
			Counter inTransaction = PlsqlPackages.create(Counter.class, transactionOn(connection));
			assertThatThrownBy(inTransaction::next).isInstanceOfSatisfying(PlsqlExecutionException.class,
					e -> assertThat(e.getCode()).isEqualTo(terminatedAtTheCall ? 28 : 4068));
			SQLException onClose = null;
			try {
				connection.close();
			} catch (SQLException e) {
				onClose = e;
			}
			if (terminatedAtTheCall) {
				assertThat((Throwable) onClose).as("the connection, already evicted, closed without an error").isNull();
			} else {
				assertThat((Throwable) onClose).as("the rollback of close(), on a session that ended")
						.isInstanceOf(java.sql.SQLRecoverableException.class);
			}

			assertThat(PlsqlPackages.create(Counter.class, hikari).next()).isEqualByComparingTo("101");
			assertThat(sessionOf(hikari)).as("the pool's connection, on a new session").isNotEqualTo(before);
		}
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				ResultSet rows = s.executeQuery("SELECT COUNT(*) FROM deploy_log")) {
			rows.next();
			assertThat(rows.getInt(1)).as("the row inserted before the call, undone with the session").isZero();
		}
	}

	/**
	 * The Autonomous Database, 19c and 26ai, does not let a regular user set {@code SESSION_EXIT_ON_PACKAGE_STATE_ERROR}:
	 * {@code ORA-01031}, and with it the pool, whose every new connection runs the statement, does not start (#265).
	 */
	@Test
	@DisplayName("SESSION_EXIT_ON_PACKAGE_STATE_ERROR on the Autonomous Database: refused with ORA-01031, and the pool"
			+ " does not start")
	void session_exit_refused_on_the_autonomous_database() throws SQLException {
		assumeTrue(autonomousDatabase(), "only the Autonomous Database refuses the setting");
		HikariConfig config = new HikariConfig();
		config.setConnectionInitSql("ALTER SESSION SET SESSION_EXIT_ON_PACKAGE_STATE_ERROR = TRUE");
		assertThatThrownBy(() -> pool(config).close()).cause().isInstanceOfSatisfying(SQLException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(1031));
	}

	@Test
	@DisplayName("an attribute added without downtime: release 1 ready for it, the DDL, the pool renewed, release 2")
	void attribute_added_without_downtime() {
		ddl("BEGIN EXECUTE IMMEDIATE 'DROP PACKAGE evolve_pkg'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"BEGIN EXECUTE IMMEDIATE 'DROP TYPE evolve_t FORCE'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"CREATE TYPE evolve_t AS OBJECT (id NUMBER, name VARCHAR2(30))", EVOLVE_SPEC, EVOLVE_BODY_WITHOUT);
		try (HikariDataSource hikari = pool(new HikariConfig())) {
			// step 1: release 1 runs, before the schema has EMAIL
			Release1.Customers release1 = PlsqlPackages.create(Release1.Customers.class, hikari);
			assertThat(release1.find()).isEqualTo(new Release1.Customer(1L, "Ana"));
			assertThat(release1.save(new Release1.Customer(1L, "Ana"))).isEqualTo("Ana");

			// step 2: the schema gains EMAIL, at the end, nullable; the pool's connections renewed right after
			ddl("ALTER TYPE evolve_t ADD ATTRIBUTE (email VARCHAR2(100)) CASCADE", EVOLVE_BODY_WITH);
			hikari.getHikariPoolMXBean().softEvictConnections();
			// described before the change: refused once, the value not of the shape it described, then read again
			assertThatThrownBy(release1::find).isInstanceOf(PlsqlExecutionException.class)
					.hasMessageContaining("came back with 3 attributes, but this proxy described it with 2");
			assertThat(release1.find()).isEqualTo(new Release1.Customer(1L, "Ana"));
			assertThat(release1.save(new Release1.Customer(1L, "Ana"))).isEqualTo("Ana/NULL");

			// step 3: release 2 maps EMAIL
			Release2.Customers release2 = PlsqlPackages.create(Release2.Customers.class, hikari);
			assertThat(release2.find()).isEqualTo(new Release2.Customer(1L, "Ana", "ana@example.com"));
			assertThat(release2.save(new Release2.Customer(1L, "Ana", "x@example.com"))).isEqualTo("Ana/x@example.com");
		} finally {
			ddl("DROP PACKAGE evolve_pkg", "DROP TYPE evolve_t FORCE");
		}
	}

	@Test
	@DisplayName("an attribute dropped without downtime: a release that no longer maps it, the DDL, the pool renewed")
	void attribute_dropped_without_downtime() {
		ddl("BEGIN EXECUTE IMMEDIATE 'DROP PACKAGE evolve_pkg'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"BEGIN EXECUTE IMMEDIATE 'DROP TYPE evolve_t FORCE'; EXCEPTION WHEN OTHERS THEN NULL; END;",
				"CREATE TYPE evolve_t AS OBJECT (id NUMBER, name VARCHAR2(30), email VARCHAR2(100))", EVOLVE_SPEC,
				EVOLVE_BODY_WITH);
		try (HikariDataSource hikari = pool(new HikariConfig())) {
			Leaving.Customers leaving = PlsqlPackages.create(Leaving.Customers.class, hikari);
			assertThat(leaving.find()).isEqualTo(new Leaving.Customer(1L, "Ana"));

			ddl("ALTER TYPE evolve_t DROP ATTRIBUTE email CASCADE", EVOLVE_BODY_WITHOUT);
			hikari.getHikariPoolMXBean().softEvictConnections();
			assertThatThrownBy(leaving::find).isInstanceOf(PlsqlExecutionException.class)
					.hasMessageContaining("came back with 2 attributes, but this proxy described it with 3");
			assertThat(leaving.find()).isEqualTo(new Leaving.Customer(1L, "Ana"));
		} finally {
			ddl("DROP PACKAGE evolve_pkg", "DROP TYPE evolve_t FORCE");
		}
	}
}
