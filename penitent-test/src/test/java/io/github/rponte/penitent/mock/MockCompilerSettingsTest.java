package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;

/**
 * What the mocks compile in the test's edition in place of a real unit, a mocked body, a copy of another schema's
 * package, or a unit compiled there again, keeps the real unit's PL/SQL compiler settings, not those of the mocks'
 * session (#744): a {@code CREATE OR REPLACE}, or an {@code ALTER ... COMPILE} without {@code REUSE SETTINGS}, takes
 * them from the session. Each unit here is compiled with settings of its own, none the session's, which sets others.
 */
class MockCompilerSettingsTest {

	/** The schema of the mocks. */
	private static final String MOCKS = "PENITENT_IT_MOCKS_SETTINGS";

	/** Another schema, prepared by {@link PlsqlMocks#prepareOtherSchema}, whose package is named with its owner. */
	private static final String LEDGER = "PENITENT_IT_MOCKS_SETTINGS_LEDGER";

	/** Another schema, without editions, whose package is called through a public synonym. */
	private static final String TARGET = "PENITENT_IT_MOCKS_SETTINGS_TARGET";

	/** The real units' settings: none is the session's. */
	private static final String SETTINGS = "PLSQL_OPTIMIZE_LEVEL = 1 PLSQL_CODE_TYPE = NATIVE PLSQL_WARNINGS ="
			+ " 'ENABLE:ALL' NLS_LENGTH_SEMANTICS = CHAR PLSQL_CCFLAGS = 'cs:1' PLSCOPE_SETTINGS = 'IDENTIFIERS:ALL'";

	/** The session's, set on each connection of the pool. */
	private static final String SESSION = "BEGIN EXECUTE IMMEDIATE 'ALTER SESSION SET PLSQL_CCFLAGS = ''session:7''';"
			+ " EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_LENGTH_SEMANTICS = BYTE'; END;";

	/** A routine whose answer tells the settings: the flag, and a VARCHAR2(3) that holds 3 characters only in CHAR. */
	private static final String ECHO = "FUNCTION echo(p VARCHAR2) RETURN VARCHAR2 IS v VARCHAR2(3); BEGIN v := p;"
			+ " RETURN $IF $$cs = 1 $THEN 'flag ' $ELSE 'noflag ' $END || v; END;";

	private static final String BODY = " AS FUNCTION stubbed RETURN NUMBER IS BEGIN RETURN 1; END; " + ECHO + " END;";

	private static final String SPEC = " AS FUNCTION stubbed RETURN NUMBER; FUNCTION echo(p VARCHAR2) RETURN VARCHAR2;"
			+ " END;";

	/** Multibyte: 3 characters, 6 bytes. */
	private static final String VALUE = "ããã";

	@PlsqlPackage("CS_OWN")
	interface Own {
		BigDecimal stubbed();

		String echo(String p);
	}

	@PlsqlPackage(value = "CS_RATES", schema = LEDGER)
	interface Rates {
		BigDecimal stubbed();

		String echo(String p);
	}

	/** Through its public synonym. */
	@PlsqlPackage("CS_PUB")
	interface Pub {
		BigDecimal stubbed();

		String echo(String p);
	}

	/** Calls CS_PUB through its public synonym, compiled with settings of its own. */
	@PlsqlPackage("CS_PUB_CALLER")
	interface PubCaller {
		String echo(String p);
	}

	@PlsqlSchema
	interface Standalone {
		String csFn(String p);
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchemas() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		String pw = "\"" + OracleUnderTest.PASSWORD + "\"";
		oracle.executeAsAdmin(
				"CREATE USER " + LEDGER + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE OR REPLACE PACKAGE " + LEDGER + ".cs_rates" + SPEC,
				"CREATE OR REPLACE PACKAGE BODY " + LEDGER + ".cs_rates" + BODY,
				"ALTER PACKAGE " + LEDGER + ".cs_rates COMPILE BODY " + SETTINGS + " REUSE SETTINGS",
				"CREATE USER " + TARGET + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE OR REPLACE PACKAGE " + TARGET + ".cs_pub" + SPEC,
				"ALTER PACKAGE " + TARGET + ".cs_pub COMPILE SPECIFICATION " + SETTINGS + " REUSE SETTINGS",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".cs_pub" + BODY,
				"ALTER PACKAGE " + TARGET + ".cs_pub COMPILE BODY " + SETTINGS + " REUSE SETTINGS",
				"CREATE OR REPLACE PUBLIC SYNONYM cs_pub FOR " + TARGET + ".cs_pub",
				"CREATE USER " + MOCKS + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + MOCKS,
				"GRANT EXECUTE ON " + LEDGER + ".cs_rates TO " + MOCKS,
				"GRANT EXECUTE ON " + TARGET + ".cs_pub TO " + MOCKS);
		pool = new HikariDataSource();
		pool.setJdbcUrl(oracle.jdbcUrl());
		pool.setUsername(MOCKS);
		pool.setPassword(OracleUnderTest.PASSWORD);
		pool.setMaximumPoolSize(3);
		pool.setInitializationFailTimeout(Duration.ofSeconds(30).toMillis());
		pool.setConnectionInitSql(SESSION);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, MOCKS);
		TestDatabase.execute(pool,
				"CREATE OR REPLACE PACKAGE cs_own" + SPEC,
				"CREATE OR REPLACE PACKAGE BODY cs_own" + BODY,
				"ALTER PACKAGE cs_own COMPILE BODY " + SETTINGS + " REUSE SETTINGS",
				"CREATE OR REPLACE " + ECHO.replace("FUNCTION echo", "FUNCTION cs_fn"),
				"ALTER FUNCTION cs_fn COMPILE " + SETTINGS + " REUSE SETTINGS",
				"CREATE OR REPLACE PACKAGE cs_pub_caller AS FUNCTION echo(p VARCHAR2) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY cs_pub_caller AS FUNCTION echo(p VARCHAR2) RETURN VARCHAR2 IS v"
						+ " VARCHAR2(3); BEGIN v := p; RETURN cs_pub.echo(v); END; END;",
				"ALTER PACKAGE cs_pub_caller COMPILE BODY " + SETTINGS + " REUSE SETTINGS");
		PlsqlMocks.prepareOtherSchema(TestDatabase.adminPool(), MOCKS, LEDGER);
		dataSource = PlsqlMocks.wrap(pool);
	}

	@AfterAll
	static void closePool() {
		if (pool != null) {
			pool.close();
		}
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a package of the schema: the routine without a stub answers as the real one, the body in the test's"
			+ " edition has the real body's settings")
	void own_package() throws SQLException {
		when(mocks.mock(Own.class).stubbed()).thenReturn(new BigDecimal("42"));

		Own own = PlsqlPackages.create(Own.class, dataSource);
		assertThat(own.stubbed()).isEqualByComparingTo("42");
		assertThat(own.echo(VALUE)).isEqualTo("flag " + VALUE);
		assertThat(settings(dataSource, MOCKS, "CS_OWN")).isEqualTo(settings(pool, MOCKS, "CS_OWN"));
	}

	@Test
	@DisplayName("a standalone function: replaced in the test's edition with the real one's settings")
	void standalone_function() throws SQLException {
		when(mocks.mock(Standalone.class).csFn("x")).thenReturn("stubbed");

		assertThat(PlsqlPackages.create(Standalone.class, dataSource).csFn("x")).isEqualTo("stubbed");
		assertThat(settings(dataSource, MOCKS, "CS_FN")).isEqualTo(settings(pool, MOCKS, "CS_FN"));
	}

	@Test
	@DisplayName("another schema's package named with its owner: its body, replaced under its owner, keeps its"
			+ " settings")
	void under_its_owner() throws SQLException {
		when(mocks.mock(Rates.class).stubbed()).thenReturn(new BigDecimal("42"));

		Rates rates = PlsqlPackages.create(Rates.class, dataSource);
		assertThat(rates.stubbed()).isEqualByComparingTo("42");
		assertThat(rates.echo(VALUE)).isEqualTo("flag " + VALUE);
		assertThat(settings(dataSource, LEDGER, "CS_RATES")).isEqualTo(settings(pool, LEDGER, "CS_RATES"));
	}

	@Test
	@DisplayName("another schema's package through a public synonym: the copy takes its spec's settings, and a unit of"
			+ " the schema calling it, compiled again in the test's edition, keeps its own")
	void copy_and_callers() throws SQLException {
		when(mocks.mock(Pub.class).stubbed()).thenReturn(new BigDecimal("42"));

		Pub pub = PlsqlPackages.create(Pub.class, dataSource);
		assertThat(pub.stubbed()).isEqualByComparingTo("42");
		assertThat(pub.echo(VALUE)).isEqualTo("flag " + VALUE);
		assertThat(PlsqlPackages.create(PubCaller.class, dataSource).echo(VALUE)).isEqualTo("flag " + VALUE);
		String spec = settings(pool, TARGET, "CS_PUB").get(0);
		assertThat(settings(dataSource, MOCKS, "CS_PUB")).containsExactly(spec, spec.replace("PACKAGE ",
				"PACKAGE BODY "));
		assertThat(settings(dataSource, MOCKS, "CS_PUB_CALLER")).isEqualTo(settings(pool, MOCKS, "CS_PUB_CALLER"));
	}

	@Test
	@DisplayName("a script replacing a spec without its body: the body, compiled again in the test's edition, keeps"
			+ " its settings")
	void script_spec_alone() throws SQLException {
		mocks.applyScriptText("CREATE OR REPLACE PACKAGE cs_own AS c_version CONSTANT NUMBER := 2;"
				+ " FUNCTION stubbed RETURN NUMBER; FUNCTION echo(p VARCHAR2) RETURN VARCHAR2; END;\n/\n");

		assertThat(PlsqlPackages.create(Own.class, dataSource).echo(VALUE)).isEqualTo("flag " + VALUE);
		assertThat(settings(dataSource, MOCKS, "CS_OWN").get(1)).isEqualTo(settings(pool, MOCKS, "CS_OWN").get(1));
	}

	@Test
	@DisplayName("after the stubs, every connection of the pool has the session's own settings")
	void session_settings_kept() throws SQLException {
		when(mocks.mock(Own.class).stubbed()).thenReturn(new BigDecimal("42"));
		when(mocks.mock(Rates.class).stubbed()).thenReturn(new BigDecimal("42"));
		when(mocks.mock(Pub.class).stubbed()).thenReturn(new BigDecimal("42"));
		when(mocks.mock(Standalone.class).csFn("x")).thenReturn("stubbed");

		List<Connection> all = new ArrayList<>();
		try {
			for (int i = 0; i < 3; i++) {
				all.add(pool.getConnection());
			}
			for (Connection connection : all) {
				try (Statement statement = connection.createStatement()) {
					statement.execute("CREATE OR REPLACE PROCEDURE cs_probe IS BEGIN NULL; END;");
					try (ResultSet rows = statement.executeQuery("SELECT s.PLSQL_CCFLAGS || ' ' || s.NLS_LENGTH_SEMANTICS"
							+ " || ' ' || s.PLSQL_OPTIMIZE_LEVEL || ' ' || s.PLSQL_CODE_TYPE || ' ' || s.PLSQL_WARNINGS"
							+ " || ' ' || s.PLSCOPE_SETTINGS || ' ' || n.VALUE FROM USER_PLSQL_OBJECT_SETTINGS s,"
							+ " NLS_SESSION_PARAMETERS n WHERE s.NAME = 'CS_PROBE' AND n.PARAMETER ="
							+ " 'NLS_LENGTH_SEMANTICS'")) {
						rows.next();
						assertThat(rows.getString(1))
								.isEqualTo("session:7 BYTE 2 INTERPRETED DISABLE:ALL IDENTIFIERS:NONE BYTE");
					}
				}
			}
		} finally {
			for (Connection connection : all) {
				connection.close();
			}
			TestDatabase.execute(pool, "DROP PROCEDURE cs_probe");
		}
	}

	/** The compiler settings of {@code owner.name}'s units, as {@code source}'s sessions see them, by type. */
	private static List<String> settings(DataSource source, String owner, String name) throws SQLException {
		List<String> values = new ArrayList<>();
		try (Connection connection = source.getConnection(); PreparedStatement select = connection.prepareStatement(
				"SELECT TYPE || ' ' || PLSQL_OPTIMIZE_LEVEL || ' ' || PLSQL_CODE_TYPE || ' ' || PLSQL_WARNINGS || ' '"
						+ " || NLS_LENGTH_SEMANTICS || ' ' || PLSQL_CCFLAGS || ' ' || PLSCOPE_SETTINGS FROM"
						+ " ALL_PLSQL_OBJECT_SETTINGS WHERE OWNER = ? AND NAME = ? ORDER BY TYPE")) {
			select.setString(1, owner);
			select.setString(2, name);
			try (ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					values.add(rows.getString(1));
				}
			}
		}
		return values;
	}
}
