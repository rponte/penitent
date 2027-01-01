package io.github.rponte.penitent.mock;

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
 * A stub of a package of another schema, named with its owner by the interface or by a unit of the schema of the mocks,
 * is refused before anything is compiled, whether that schema editions its packages or not, unless
 * {@code penitent-mock-admin-other-schema.sql} prepared it (#705, #737, #742): see {@link OwnerQualifiedMocksTest}. Before, its
 * body, read without its owner from {@code ALL_SOURCE}, was compiled in the schema of the mocks, where it did not
 * compile, and the stub was accepted with no effect. Called through a synonym, without its owner, it is stubbed: see
 * {@link OtherSchemaMocksTest}.
 */
class StubOtherSchemaPackageTest {

	/** Another schema whose packages are editioned, created here. */
	static final String CARRIERS = "PENITENT_IT_MOCKS_CARRIERS";

	/**
	 * Another schema without editions, created here: not {@link TestDatabase#REGISTRY}, of which other tests check that
	 * it holds no package.
	 */
	static final String LEDGER = "PENITENT_IT_MOCKS_LEDGER";

	/** The schema of the mocks, as the dictionary names it. */
	private static final String MOCKS = OracleUnderTest.USER.toUpperCase(java.util.Locale.ROOT);

	@PlsqlPackage(value = "OSP_RATES", schema = LEDGER)
	interface LedgerRates {
		BigDecimal getRate(String pFrom);
	}

	@PlsqlPackage(value = "OSP_RATES", schema = CARRIERS)
	interface CarriersRates {
		BigDecimal getRate(String pFrom);
	}

	/** Created by its owner, whose source names no schema; OSP_RATES is created by the administrator with it. */
	@PlsqlPackage(value = "OSP_OWN_RATES", schema = CARRIERS)
	interface CarriersOwnRates {
		BigDecimal getRate(String pFrom);
	}

	/** Another schema's package, through a private synonym of the schema of the mocks. */
	@PlsqlPackage("OSP_RATES_SYN")
	interface SynonymRates {
		BigDecimal getRate(String pFrom);
	}

	/** A package of the schema of the mocks, calling the other schemas' packages with their owner. */
	@PlsqlPackage("OSP_CALLER")
	interface Caller {
		BigDecimal ledgerRate();

		BigDecimal carriersRate();

		BigDecimal carriersOwnRate();
	}

	private static DataSource pool;
	private static DataSource dataSource;
	private static HikariDataSource carriersPool;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		String ledger = LEDGER;
		oracle.executeAsAdmin(
				"CREATE USER " + LEDGER + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				"CREATE OR REPLACE PACKAGE " + ledger + ".OSP_RATES AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER;"
						+ " END;",
				"CREATE OR REPLACE PACKAGE BODY " + ledger + ".OSP_RATES AS FUNCTION get_rate(p_from VARCHAR2) RETURN"
						+ " NUMBER IS BEGIN RETURN 10; END; END;",
				"GRANT EXECUTE ON " + ledger + ".OSP_RATES TO " + OracleUnderTest.USER,
				// lets the schema of the mocks read the body in ALL_SOURCE, without a privilege to create code there
				"GRANT DEBUG ON " + ledger + ".OSP_RATES TO " + OracleUnderTest.USER,
				"CREATE USER " + CARRIERS + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				"GRANT CREATE SESSION, CREATE PROCEDURE TO " + CARRIERS,
				"ALTER USER " + CARRIERS + " ENABLE EDITIONS FOR PACKAGE",
				"CREATE OR REPLACE PACKAGE " + CARRIERS + ".OSP_RATES AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER;"
						+ " END;",
				"CREATE OR REPLACE PACKAGE BODY " + CARRIERS + ".OSP_RATES AS FUNCTION get_rate(p_from VARCHAR2) RETURN"
						+ " NUMBER IS BEGIN RETURN 20; END; END;",
				"GRANT EXECUTE ON " + CARRIERS + ".OSP_RATES TO " + OracleUnderTest.USER,
				"GRANT DEBUG ON " + CARRIERS + ".OSP_RATES TO " + OracleUnderTest.USER);
		carriersPool = TestDatabase.newPool(CARRIERS);
		TestDatabase.execute(carriersPool,
				"CREATE OR REPLACE PACKAGE osp_own_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY osp_own_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER IS"
						+ " BEGIN RETURN 30; END; END;",
				"GRANT EXECUTE ON osp_own_rates TO " + OracleUnderTest.USER,
				"GRANT DEBUG ON osp_own_rates TO " + OracleUnderTest.USER);
		TestDatabase.execute(pool,
				"CREATE OR REPLACE SYNONYM osp_rates_syn FOR " + ledger + ".OSP_RATES",
				"CREATE OR REPLACE PACKAGE osp_caller AS FUNCTION ledger_rate RETURN NUMBER;"
						+ " FUNCTION carriers_rate RETURN NUMBER; FUNCTION carriers_own_rate RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY osp_caller AS"
						+ " FUNCTION ledger_rate RETURN NUMBER IS BEGIN RETURN " + ledger + ".osp_rates.get_rate('X');"
						+ " END;"
						+ " FUNCTION carriers_rate RETURN NUMBER IS BEGIN RETURN " + CARRIERS + ".osp_rates.get_rate('X');"
						+ " END;"
						+ " FUNCTION carriers_own_rate RETURN NUMBER IS BEGIN RETURN " + CARRIERS
						+ ".osp_own_rates.get_rate('X'); END; END;");
		dataSource = PlsqlMocks.wrap(pool);
	}

	@AfterAll
	static void closePool() {
		if (carriersPool != null) {
			carriersPool.close();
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
	@DisplayName("with its owner, of a schema that does not edition its packages, readable in ALL_SOURCE: refused, nothing compiled")
	void not_editioned() {
		LedgerRates rates = mocks.mock(LedgerRates.class);

		assertThatThrownBy(() -> when(rates.getRate("X")).thenReturn(new BigDecimal("99")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(LEDGER + ".OSP_RATES is a package of the schema " + LEDGER + ", and the interface, and"
						+ " OSP_CALLER (PACKAGE BODY) name it with its owner, " + LEDGER + ", so a call there never"
						+ " reaches a mock of it unless the mocks replace its body in the test's edition, and " + LEDGER
						+ " does not edition its packages, so that would replace it for good. Call it through a synonym,"
						+ " without its owner, in the interface's @PlsqlPackage, leaving the schema out, and in that unit,"
						+ " in calls and types alike, which the dictionary does not tell apart, and stub it again; or, on a"
						+ " test database, let the mocks replace it in the test's edition: as a DBA, apply"
						+ " penitent-mock-admin-other-schema.sql, with schema " + MOCKS + " and other_schema " + LEDGER
						+ ", or call PlsqlMocks.prepareOtherSchema(admin, \"" + MOCKS + "\", \"" + LEDGER + "\"), which enables"
						+ " editions in " + LEDGER + " for good and lets " + MOCKS + " create or replace code in any schema");
		assertThat(PlsqlPackages.create(Caller.class, dataSource).ledgerRate()).isEqualByComparingTo("10");
		assertThat(objectsNamed("OSP_RATES")).isEmpty();
	}

	@Test
	@DisplayName("with its owner, of a schema editioned by hand, with CREATE ANY PROCEDURE but without EXECUTE on"
			+ " PENITENT_MOCK, which penitent-mock-admin-other-schema.sql grants: refused, nothing compiled")
	void editioned() {
		TestDatabase.oracle().executeAsAdmin("GRANT CREATE ANY PROCEDURE TO " + OracleUnderTest.USER);
		try {
			CarriersRates rates = mocks.mock(CarriersRates.class);
			CarriersOwnRates own = mocks.mock(CarriersOwnRates.class);

			assertThatThrownBy(() -> when(rates.getRate("X")).thenReturn(new BigDecimal("99")))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith(CARRIERS + ".OSP_RATES is a package of the schema " + CARRIERS);
			assertThatThrownBy(() -> when(own.getRate("X")).thenReturn(new BigDecimal("98")))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith(CARRIERS + ".OSP_OWN_RATES is a package of the schema " + CARRIERS);
			Caller caller = PlsqlPackages.create(Caller.class, dataSource);
			assertThat(caller.carriersRate()).isEqualByComparingTo("20");
			assertThat(caller.carriersOwnRate()).isEqualByComparingTo("30");
			assertThat(objectsNamed("OSP_RATES")).isEmpty();
			assertThat(objectsNamed("OSP_OWN_RATES")).isEmpty();
		} finally {
			TestDatabase.oracle().executeAsAdmin("REVOKE CREATE ANY PROCEDURE FROM " + OracleUnderTest.USER);
		}
	}

	@Test
	@DisplayName("through a private synonym, with a unit naming it with its owner: refused, naming the package")
	void through_synonym() {
		SynonymRates rates = mocks.mock(SynonymRates.class);

		assertThatThrownBy(() -> when(rates.getRate("X")).thenReturn(new BigDecimal("99")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith(LEDGER + ".OSP_RATES is a package of the schema " + LEDGER);
		assertThat(PlsqlPackages.create(SynonymRates.class, dataSource).getRate("X")).isEqualByComparingTo("10");
		assertThat(objectsNamed("OSP_RATES")).isEmpty();
	}

	/** The schema of the mocks' own objects of that name, in any edition: a stub compiled in the wrong schema. */
	private static List<String> objectsNamed(String name) {
		List<String> values = new ArrayList<>();
		try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery("SELECT object_type || ' ' || edition_name FROM user_objects_ae"
						+ " WHERE object_name = '" + name + "'")) {
			while (rows.next()) {
				values.add(rows.getString(1));
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
		return values;
	}
}
