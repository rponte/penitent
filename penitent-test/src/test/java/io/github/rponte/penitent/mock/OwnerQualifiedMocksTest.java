package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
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

/**
 * A routine of another schema's package named with its owner, by the interface or by a unit of the schema of the
 * mocks, is stubbed in a schema prepared by {@link PlsqlMocks#prepareOtherSchema} (#742): its body is replaced in the
 * test's edition, under its owner, and goes with the edition. See {@link OwnerQualifiedRefusalsTest} for what is
 * refused, and {@link OtherSchemaMocksTest} for a package called through a synonym.
 */
class OwnerQualifiedMocksTest {

	/** The schema of the mocks. */
	private static final String MOCKS = "PENITENT_IT_MOCKS_OWNER";

	/** The other schema, prepared by {@link PlsqlMocks#prepareOtherSchema}, whose packages are stubbed. */
	private static final String LEDGER = "PENITENT_IT_MOCKS_OWNER_LEDGER";

	/** Named with its owner; LABEL takes a column's %TYPE of its own schema. */
	@PlsqlPackage(value = "OQO_RATES", schema = LEDGER)
	interface Rates {
		BigDecimal getRate(String pFrom);

		String label(String pCode);
	}

	/** Its body is wrapped. */
	@PlsqlPackage(value = "OQO_WRAPPED", schema = LEDGER)
	interface Wrapped {
		BigDecimal f();
	}

	/** Calls the other schema's package with its owner, compiled before the test. */
	@PlsqlPackage("OQO_CALLER")
	interface Caller {
		BigDecimal rate();

		String label(String code);
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;
	private static List<String> ledgerObjects;
	private static String firstCall;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchemas() throws SQLException {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		String pw = "\"" + OracleUnderTest.PASSWORD + "\"";
		oracle.executeAsAdmin(
				"CREATE USER " + LEDGER + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE TABLE " + LEDGER + ".oqo_codes (code VARCHAR2(10))",
				"CREATE OR REPLACE PACKAGE " + LEDGER + ".oqo_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER;"
						+ " FUNCTION label(p_code oqo_codes.code%TYPE) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY " + LEDGER + ".oqo_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN"
						+ " NUMBER IS BEGIN RETURN 10; END; FUNCTION label(p_code oqo_codes.code%TYPE) RETURN VARCHAR2 IS"
						+ " BEGIN RETURN 'L' || p_code; END; END;",
				"CREATE OR REPLACE PACKAGE " + LEDGER + ".oqo_wrapped AS FUNCTION f RETURN NUMBER; END;",
				"BEGIN DBMS_DDL.CREATE_WRAPPED('CREATE OR REPLACE PACKAGE BODY " + LEDGER + ".oqo_wrapped AS FUNCTION f"
						+ " RETURN NUMBER IS BEGIN RETURN 5; END; END;'); END;",
				"CREATE USER " + MOCKS + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + MOCKS,
				"GRANT EXECUTE ON " + LEDGER + ".oqo_rates TO " + MOCKS,
				"GRANT EXECUTE ON " + LEDGER + ".oqo_wrapped TO " + MOCKS);
		pool = TestDatabase.newPool(MOCKS);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, MOCKS);
		TestDatabase.execute(pool,
				"CREATE OR REPLACE PACKAGE oqo_caller AS FUNCTION rate RETURN NUMBER;"
						+ " FUNCTION label(code VARCHAR2) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY oqo_caller AS"
						+ " FUNCTION rate RETURN NUMBER IS BEGIN RETURN " + LEDGER + ".oqo_rates.get_rate('X'); END;"
						+ " FUNCTION label(code VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN " + LEDGER
						+ ".oqo_rates.label(code); END; END;",
				// a compiler setting of its own, which the script's compilation has to keep
				"ALTER PACKAGE oqo_caller COMPILE BODY PLSQL_CCFLAGS = 'oqo:1' REUSE SETTINGS");
		PlsqlMocks.prepareOtherSchema(TestDatabase.adminPool(), MOCKS, LEDGER);
		// OQO_CALLER, compiled before, and a session of the pool open before: the first call after, which failed once
		// with ORA-04068 and ORA-04065 unless the script compiled OQO_CALLER again
		try {
			firstCall = PlsqlPackages.create(Caller.class, pool).rate().toPlainString();
		} catch (RuntimeException e) {
			firstCall = e.getMessage();
		}
		dataSource = PlsqlMocks.wrap(pool);
		ledgerObjects = ledgerObjects();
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
	@DisplayName("named with its owner: the stub answers, from Java and from a unit compiled before, the routine without"
			+ " one answers as the other schema's, and a session outside the edition sees the real one")
	void with_its_owner() throws SQLException {
		Caller caller = PlsqlPackages.create(Caller.class, dataSource);
		assertThat(caller.rate()).isEqualByComparingTo("10");
		Rates rates = mocks.mock(Rates.class);

		when(rates.getRate("X")).thenReturn(new BigDecimal("42"));

		assertThat(PlsqlPackages.create(Rates.class, dataSource).getRate("X")).isEqualByComparingTo("42");
		assertThat(caller.rate()).isEqualByComparingTo("42");
		assertThat(caller.label("7")).isEqualTo("L7");
		verify(rates, PlsqlMocks.times(2)).getRate("X");
		assertThat(values(TestDatabase.adminPool(), "SELECT " + LEDGER + ".oqo_rates.get_rate('X') FROM DUAL"))
				.containsExactly("10");
	}

	@Test
	@DisplayName("a unit of the schema of the mocks compiled before prepareOtherSchema answers at its first call after,"
			+ " its compiler settings kept")
	void compiled_before() throws SQLException {
		assertThat(firstCall).isEqualTo("10");
		assertThat(values(pool, "SELECT PLSQL_CCFLAGS FROM USER_PLSQL_OBJECT_SETTINGS WHERE NAME = 'OQO_CALLER' AND"
				+ " TYPE = 'PACKAGE BODY'")).containsExactly("oqo:1");
	}

	@Test
	@DisplayName("a routine taking a column's %TYPE of its own schema: the stub answers")
	void type_of_its_own_schema() {
		Rates rates = mocks.mock(Rates.class);

		when(rates.label("7")).thenReturn("stubbed");

		assertThat(PlsqlPackages.create(Caller.class, dataSource).label("7")).isEqualTo("stubbed");
	}

	@Test
	@DisplayName("after the test, the other schema's package answers again, and nothing of the edition is left there")
	void gone_with_the_edition() {
		when(mocks.mock(Rates.class).getRate("X")).thenReturn(new BigDecimal("-42"));
		mocks.end();
		mocks.begin();

		assertThat(PlsqlPackages.create(Caller.class, dataSource).rate()).isEqualByComparingTo("10");
		assertThat(ledgerObjects()).isEqualTo(ledgerObjects);
	}

	@Test
	@DisplayName("a wrapped body: refused, the real one answering")
	void wrapped_body() {
		Wrapped wrapped = mocks.mock(Wrapped.class);

		assertThatThrownBy(() -> when(wrapped.f()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(LEDGER + ".OQO_WRAPPED is a package of the schema " + LEDGER + ", and its body is wrapped,"
						+ " so the mocks cannot replace it in the test's edition. Put a package of " + MOCKS + " in front"
						+ " of it, which the code under test calls, and stub that one");
		assertThat(PlsqlPackages.create(Wrapped.class, dataSource).f()).isEqualByComparingTo("5");
		assertThat(ledgerObjects()).isEqualTo(ledgerObjects);
	}

	@Test
	@DisplayName("prepareOtherSchema: editions enabled in the other schema, the grants given; applied again, nothing"
			+ " changes")
	void prepared_again() throws SQLException {
		PlsqlMocks.prepareOtherSchema(TestDatabase.adminPool(), MOCKS, LEDGER);

		assertThat(values(TestDatabase.adminPool(), "SELECT OBJECT_TYPE FROM DBA_EDITIONED_TYPES WHERE SCHEMA = '"
				+ LEDGER + "' ORDER BY 1")).containsExactly("FUNCTION", "PACKAGE", "PACKAGE BODY", "PROCEDURE", "VIEW");
		assertThat(values(TestDatabase.adminPool(), "SELECT PRIVILEGE FROM DBA_TAB_PRIVS WHERE GRANTEE = '" + LEDGER
				+ "' AND OWNER = '" + MOCKS + "' AND TABLE_NAME = 'PENITENT_MOCK'")).containsExactly("EXECUTE");
		assertThat(values(TestDatabase.adminPool(), "SELECT PRIVILEGE FROM DBA_SYS_PRIVS WHERE GRANTEE = '" + MOCKS
				+ "' AND PRIVILEGE = 'CREATE ANY PROCEDURE'")).containsExactly("CREATE ANY PROCEDURE");
		assertThat(ledgerObjects()).isEqualTo(ledgerObjects);
	}

	/** The other schema's objects, in every edition, with their status. */
	private static List<String> ledgerObjects() {
		try {
			return values(TestDatabase.adminPool(), "SELECT OBJECT_NAME || ' ' || OBJECT_TYPE || ' ' || EDITION_NAME"
					+ " || ' ' || STATUS || ' ' || TO_CHAR(LAST_DDL_TIME, 'YYYY-MM-DD HH24:MI:SS') FROM DBA_OBJECTS_AE"
					+ " WHERE OWNER = '" + LEDGER + "' ORDER BY 1");
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static List<String> values(DataSource source, String sql) throws SQLException {
		List<String> values = new ArrayList<>();
		try (Connection connection = source.getConnection(); Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery(sql)) {
			while (rows.next()) {
				values.add(rows.getString(1));
			}
		}
		return values;
	}
}
