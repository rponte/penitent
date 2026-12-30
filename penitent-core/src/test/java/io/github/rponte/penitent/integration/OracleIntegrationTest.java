package io.github.rponte.penitent.integration;

import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;

import com.zaxxer.hikari.HikariDataSource;

import oracle.jdbc.OracleDriver;

import io.github.rponte.penitent.PlsqlPackages;

/**
 * Starts a single Oracle, shared by all test classes, and applies the fixtures.
 *
 * <p>No Spring on purpose: that is how the library has to work for those who do not use Spring.
 * The user is a regular one, without DBA, so a test that passes here does not depend on any special
 * privilege. The pool is required: without it, one connection per call exhausts the Oracle listener
 * ({@code ORA-12516}).
 *
 * <p>The tests live outside the library's package so they only see the public API, like any
 * consumer.
 */
abstract class OracleIntegrationTest {

	/** The image the tests run against: Oracle AI Database 26ai, or the {@code oracle.database.image} property's. */
	protected static final String DATABASE_IMAGE = System.getProperty("oracle.database.image",
			"gvenzl/oracle-free:23.26.4-slim-faststart");

	private static final OracleUnderTest ORACLE = OracleUnderTest.start(DATABASE_IMAGE);

	protected static final DataSource DATA_SOURCE;

	/** The major version of the database, such as 23 for Oracle 23ai and 21 for Oracle 21c. */
	protected static final int DATABASE_MAJOR_VERSION;

	static {
		createOwnerSchema();

		Flyway.configure()
				.dataSource(ORACLE.jdbcUrl(), "penitent_it_core_owner", OracleUnderTest.PASSWORD)
				.locations("classpath:db/owner")
				.placeholderReplacement(false)
				.load()
				.migrate();

		ORACLE.executeAsAdmin("CREATE PUBLIC SYNONYM FIXTURE_OWNER_PUBLIC FOR penitent_it_core_owner.FIXTURE_OF_OWNER",
				"CREATE PUBLIC SYNONYM LEG_PUB_01 FOR penitent_it_core_owner.LEG_PUB_01_T",
				"CREATE PUBLIC SYNONYM LEG_PUB_02 FOR penitent_it_core_owner.LEG_PUB_02_T",
				"CREATE PUBLIC SYNONYM LEG_PUB_03 FOR penitent_it_core_owner.LEG_PUB_03_T",
				"CREATE PUBLIC SYNONYM PREC_SHADOWED FOR penitent_it_core_owner.PREC_SHADOWED_T",
				"CREATE PUBLIC SYNONYM PREC_BOTH FOR penitent_it_core_owner.PREC_BOTH_PUB_T",
				"CREATE PUBLIC SYNONYM PREC_PUBLIC_ONLY FOR penitent_it_core_owner.PREC_PUBLIC_ONLY_T",
				"CREATE PUBLIC SYNONYM BLOCK_PUB_ADDRESS FOR penitent_it_core_owner.OWNER_ADDRESS_T",
				"CREATE PUBLIC SYNONYM BLOCK_PUB_ITEM FOR penitent_it_core_owner.OWNER_ITEM",
				// types a routine names through a public synonym, which the dictionary records as PUBLIC's (#287)
				"CREATE PUBLIC SYNONYM PUB_SYN_ADDRESS FOR penitent_it_core_owner.SYN_ADDRESS_T",
				"CREATE PUBLIC SYNONYM PUB_SYN_NAMES FOR penitent_it_core_owner.SYN_NAMES_T",
				"CREATE PUBLIC SYNONYM PUB_SYN_TYPES FOR penitent_it_core_owner.SYN_TYPES_PKG",
				// a public synonym of a package behind a database link, which Penitent does not follow (#75)
				"CREATE PUBLIC SYNONYM REMOTE_PUB_SYN FOR remote_owner.some_pkg@penitent_no_such_link",
				// a public synonym of a package that is not there (#75)
				"CREATE PUBLIC SYNONYM BROKEN_PUB_SYN FOR penitent_it_core_owner.BROKEN_NOTHING_PKG",
				// a package of Oracle's own that is not granted to PUBLIC, with overloads and records (#281, #287)
				"GRANT EXECUTE ON SYS.DBMS_AQ TO " + OracleUnderTest.USER);

		Flyway.configure()
				.dataSource(ORACLE.jdbcUrl(), OracleUnderTest.USER, OracleUnderTest.PASSWORD)
				.locations("classpath:db/fixtures")
				.placeholderReplacement(false)
				.load()
				.migrate();

		DATA_SOURCE = newPool();
		try (Connection connection = DATA_SOURCE.getConnection()) {
			DATABASE_MAJOR_VERSION = connection.getMetaData().getDatabaseMajorVersion();
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the version of the test database", e);
		}
	}

	/**
	 * Skips the test on a database before Oracle 23ai, which has BOOLEAN only in PL/SQL: not as a column,
	 * as the attribute of an object type or in a query, as {@code select true}. The fixtures that need it
	 * are created only on 23ai, in {@code V3__additional_types.sql}.
	 */
	protected static void assumeSqlBoolean() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 23, "SQL BOOLEAN exists only from Oracle 23ai on");
	}

	/**
	 * Whether driver 23 or later runs against a database before Oracle 23ai: a null PL/SQL BOOLEAN that
	 * comes back, as a return value, an {@code OUT} or a block's {@code :result}, then reads as true or
	 * false. See {@link NullBooleanOutputTest}.
	 */
	protected static boolean nullBooleanOutputMisread() {
		return new OracleDriver().getMajorVersion() >= 23 && DATABASE_MAJOR_VERSION < 23;
	}

	/** Whether the test database binds a PL/SQL BOOLEAN: from 12c on, not 11.2 (#452). */
	protected static boolean plsqlBooleanBound() {
		return DATABASE_MAJOR_VERSION >= 12;
	}

	/** Whether the driver binds a type a package or a table declares, a RECORD or a %ROWTYPE: from 12c on (#452). */
	protected static boolean packageTypesBound() {
		return DATABASE_MAJOR_VERSION >= 12;
	}

	/**
	 * Skips the test where a RECORD or a {@code %ROWTYPE} does not go through the driver, Oracle 11.2 (#452): a block's
	 * is refused there, and a routine's goes field by field, see {@code RecordsOn11gTest}.
	 */
	protected static void assumePackageTypesBound() {
		org.junit.jupiter.api.Assumptions.assumeTrue(packageTypesBound(),
				"a RECORD or a %ROWTYPE goes field by field on Oracle 11.2, and a block's is refused: see RecordsOn11gTest");
	}

	/** Skips the test where a {@code @PlsqlBlock}'s PL/SQL {@code BOOLEAN} is refused, on 11.2 (#452). */
	protected static void assumePlsqlBooleanBound() {
		org.junit.jupiter.api.Assumptions.assumeTrue(plsqlBooleanBound(),
				"a @PlsqlBlock's PL/SQL BOOLEAN is refused on Oracle 11.2: see PlsqlBooleanOn11gTest");
	}

	/** Skips what follows in the test, from a null BOOLEAN that comes back, where {@link #nullBooleanOutputMisread()}. */
	protected static void assumeNullBooleanOutputReadable() {
		assumeFalse(nullBooleanOutputMisread(),
				"driver 23 reads a null BOOLEAN output from a database before 23ai as true or false");
	}

	/** The owner of {@code db/owner}: its packages are only visible through grants, as in production. */
	private static void createOwnerSchema() {
		ORACLE.executeAsAdmin(
				"CREATE USER penitent_it_core_owner IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ ORACLE.defaultTablespace(),
				"GRANT CREATE SESSION, CREATE TABLE, CREATE PROCEDURE, CREATE TYPE TO penitent_it_core_owner");
	}

	/** A connection as the database's administrator, which reads the statistics of another session. */
	protected static Connection adminConnection() throws java.sql.SQLException {
		return ORACLE.adminConnection();
	}

	protected static HikariDataSource newPool() {
		return newPool(OracleUnderTest.USER);
	}

	/**
	 * A pool of {@code user}'s connections, a user created with {@link #createUser}. It waits for the listener when it
	 * starts, as a running pool does: after a burst of connections the listener refuses new ones with ORA-12516 for a
	 * few seconds, and a pool tries its first connection only once by default (#418).
	 */
	protected static HikariDataSource newPool(String user) {
		HikariDataSource dataSource = new HikariDataSource();
		dataSource.setJdbcUrl(ORACLE.jdbcUrl());
		dataSource.setUsername(user);
		dataSource.setPassword(OracleUnderTest.PASSWORD);
		dataSource.setMaximumPoolSize(5);
		dataSource.setInitializationFailTimeout(java.time.Duration.ofSeconds(30).toMillis());
		return dataSource;
	}

	/** A connection as {@code user}, a user created with {@link #createUser}. */
	protected static Connection connectionAs(String user) throws SQLException {
		return java.sql.DriverManager.getConnection(ORACLE.jdbcUrl(), user, OracleUnderTest.PASSWORD);
	}

	/** Creates {@code user}, with the tests' password and a quota on the default tablespace, and grants it {@code privileges}. */
	protected static void createUser(String user, String privileges) {
		ORACLE.executeAsAdmin("CREATE USER " + user + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD
				+ "\" QUOTA UNLIMITED ON " + ORACLE.defaultTablespace(), "GRANT " + privileges + " TO " + user);
	}

	protected static <T> T pkg(Class<T> type) {
		return PlsqlPackages.create(type, DATA_SOURCE);
	}
}
