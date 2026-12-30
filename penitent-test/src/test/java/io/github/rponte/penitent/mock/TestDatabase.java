package io.github.rponte.penitent.mock;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;

/**
 * One Oracle for all the test classes of this module, started on first use, with the prerequisites of the mocks
 * applied through {@link PlsqlMocks#prepare}, and the fixtures: a package whose spec uses {@code %TYPE}, a
 * {@code SUBTYPE}, a {@code DEFAULT}, an overload and an {@code OUT}, with state and a private function, and a
 * second package that calls the first; and a table of another schema, {@value #REGISTRY}, without editions.
 */
public final class TestDatabase {

	/** A schema without editions, whose table a package of the test user takes as a {@code %ROWTYPE}. */
	static final String REGISTRY = "PENITENT_IT_MOCKS_REGISTRY";

	private static OracleUnderTest oracle;

	private static HikariDataSource pool;

	private static HikariDataSource adminPool;

	private TestDatabase() {
	}

	private static final String IMAGE = System.getProperty("oracle.database.image",
			"gvenzl/oracle-free:23.26.4-slim-faststart");

	/** The pool of the test user, as an application has it: not wrapped. */
	public static synchronized DataSource pool() {
		if (pool == null) {
			oracle = OracleUnderTest.start(IMAGE);
			pool = newPool(OracleUnderTest.USER);
			adminPool = newPool(oracle.adminUser());
			PlsqlMocks.prepare(adminPool, pool, OracleUnderTest.USER);
			createRegistry();
			createFixtures();
		}
		return pool;
	}

	/**
	 * {@link #pool()}, reached on first use, for a static field of a sample class: JUnit reads such a field, to find
	 * the extension in it, before it decides to skip the class, as the samples are skipped outside the test kit, so
	 * the database starts only for a class that runs. {@code equals}, {@code hashCode} and {@code toString} answer
	 * without it.
	 */
	public static DataSource lazyPool() {
		return (DataSource) java.lang.reflect.Proxy.newProxyInstance(TestDatabase.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> switch (method.getName()) {
					case "equals" -> proxy == args[0];
					case "hashCode" -> System.identityHashCode(proxy);
					case "toString" -> "the test pool, reached on first use";
					default -> {
						try {
							yield method.invoke(pool(), args);
						} catch (java.lang.reflect.InvocationTargetException e) {
							throw e.getCause();
						}
					}
				});
	}

	/**
	 * A pool of its own for {@code user}, which its test closes. It waits for the listener when it starts, as a running
	 * pool does: after a burst of connections the listener refuses new ones with ORA-12516 for a few seconds, and a
	 * pool tries its first connection only once by default (#418).
	 */
	public static HikariDataSource newPool(String user) {
		HikariDataSource dataSource = new HikariDataSource();
		dataSource.setJdbcUrl(oracle.jdbcUrl());
		dataSource.setUsername(user);
		dataSource.setPassword(OracleUnderTest.PASSWORD);
		dataSource.setMaximumPoolSize(3);
		dataSource.setInitializationFailTimeout(Duration.ofSeconds(30).toMillis());
		return dataSource;
	}

	public static void execute(DataSource dataSource, String... statements) {
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * The pool of the database's administrator, for what only a DBA may run: one, kept for every test, which none closes
	 * or changes. A test that needs it otherwise takes {@link #newPool} of the administrator.
	 */
	public static DataSource adminPool() {
		pool();
		return adminPool;
	}

	static OracleUnderTest oracle() {
		pool();
		return oracle;
	}

	private static void createRegistry() {
		oracle.executeAsAdmin(
				"CREATE USER " + REGISTRY + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				// a column more than FREIGHT_ITEM, so that Oracle 12.2, whose dictionary does not name a %ROWTYPE
				// argument's table, finds this one by its columns (#351)
				"CREATE TABLE " + REGISTRY + ".REGION (ID NUMBER PRIMARY KEY, UF VARCHAR2(2), NAME VARCHAR2(30))",
				// directly, not through a role: a package compiles only with direct grants
				"GRANT SELECT ON " + REGISTRY + ".REGION TO " + OracleUnderTest.USER,
				// a standalone function of another schema, which the mocks refuse to stub
				"CREATE FUNCTION " + REGISTRY + ".REGION_RATE RETURN NUMBER IS BEGIN RETURN 1; END;",
				"GRANT EXECUTE ON " + REGISTRY + ".REGION_RATE TO " + OracleUnderTest.USER);
		if (oracle.majorVersion() < 12) {
			// on Oracle 11.2, legacy, the object types the schema of the mocks cannot own there, as its editions cover
			// them: FREIGHT_BUNDLE's columns, of the same shape as its own (ORA-38818) (#454)
			oracle.executeAsAdmin("CREATE TYPE " + REGISTRY + ".FREIGHT_ITEM_T AS OBJECT (id NUMBER, uf VARCHAR2(2))",
					"CREATE TYPE " + REGISTRY + ".FREIGHT_CODES_V AS VARRAY(5) OF NUMBER",
					"GRANT EXECUTE ON " + REGISTRY + ".FREIGHT_ITEM_T TO " + OracleUnderTest.USER,
					"GRANT EXECUTE ON " + REGISTRY + ".FREIGHT_CODES_V TO " + OracleUnderTest.USER,
					// and the type evolved by ALTER TYPE, which a schema with editions cannot evolve there (ORA-22348)
					"CREATE TYPE " + REGISTRY + ".FREIGHT_EVOLVED_AGENT_T AS OBJECT (name VARCHAR2(30))",
					"ALTER TYPE " + REGISTRY + ".FREIGHT_EVOLVED_AGENT_T ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE",
					"GRANT EXECUTE ON " + REGISTRY + ".FREIGHT_EVOLVED_AGENT_T TO " + OracleUnderTest.USER);
		}
	}

	/** The statements of {@code db/fixtures/freights.sql}, each ended by a line holding only a slash. */
	private static void createFixtures() {
		String script;
		try (java.io.InputStream in = TestDatabase.class.getResourceAsStream("/db/fixtures/freights.sql")) {
			script = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		java.util.List<String> statements = new java.util.ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (String line : script.lines().toList()) {
			if (line.strip().equals("/")) {
				statements.add(current.toString().strip());
				current.setLength(0);
			} else if (!(current.isEmpty() && (line.isBlank() || line.strip().startsWith("--")))) {
				current.append(line).append('\n');
			}
		}
		execute(pool, statements.toArray(String[]::new));
	}
}
