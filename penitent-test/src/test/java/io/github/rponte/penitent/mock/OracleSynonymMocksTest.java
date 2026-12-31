package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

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
 * A routine of Oracle's packages, called through a private synonym of a schema that editions its synonyms, is stubbed
 * (#658, phase 3): the mocks compile the copy of the package under a name of their own, and replace the synonym in the
 * test's edition, pointing to it, so that the units calling through the synonym reach it, compiled again or not. The
 * synonym, of the package's name or of another, points to Oracle's package again once the edition goes.
 */
class OracleSynonymMocksTest {

	private static final String SCHEMA = "PENITENT_IT_MOCKS_ORACLE_SYN";

	/** Through the private synonym DBMS_UTILITY, of the package's own name. */
	@PlsqlPackage("DBMS_UTILITY")
	interface Utility {
		BigDecimal getTime();
	}

	/** Through the private synonym OSM_RAW, of another name. */
	@PlsqlPackage("OSM_RAW")
	interface Raw {
		BigDecimal length(byte[] r);
	}

	/** Calls both synonyms, compiled before the test. */
	@PlsqlPackage("OSM_APP")
	interface App {
		BigDecimal ticks();

		BigDecimal hash(String s);

		BigDecimal rawLength();
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchema() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		oracle.executeAsAdmin(
				"CREATE USER " + SCHEMA + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + SCHEMA);
		pool = TestDatabase.newPool(SCHEMA);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, SCHEMA);
		oracle.executeAsAdmin("ALTER USER " + SCHEMA + " ENABLE EDITIONS FOR SYNONYM");
		TestDatabase.execute(pool,
				"CREATE SYNONYM dbms_utility FOR SYS.DBMS_UTILITY",
				"CREATE SYNONYM osm_raw FOR SYS.UTL_RAW",
				"CREATE OR REPLACE PACKAGE osm_app AS FUNCTION ticks RETURN NUMBER;"
						+ " FUNCTION hash(s VARCHAR2) RETURN NUMBER; FUNCTION raw_length RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY osm_app AS FUNCTION ticks RETURN NUMBER IS BEGIN"
						+ " RETURN dbms_utility.get_time; END;"
						+ " FUNCTION hash(s VARCHAR2) RETURN NUMBER IS BEGIN"
						+ " RETURN dbms_utility.get_hash_value(s, 1, 1000000); END;"
						+ " FUNCTION raw_length RETURN NUMBER IS BEGIN RETURN osm_raw.length(HEXTORAW('ABCD')); END; END;");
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
	@DisplayName("through a private synonym of the package's name: the stub answers, from Java and from a unit compiled"
			+ " before, and the routine without one answers as Oracle's")
	void synonym_of_the_same_name() {
		App app = PlsqlPackages.create(App.class, dataSource);
		BigDecimal hash = app.hash("penitent");
		Utility utility = mocks.mock(Utility.class);

		when(utility.getTime()).thenReturn(new BigDecimal("42"));

		assertThat(PlsqlPackages.create(Utility.class, dataSource).getTime()).isEqualByComparingTo("42");
		assertThat(app.ticks()).isEqualByComparingTo("42");
		assertThat(app.hash("penitent")).isEqualByComparingTo(hash);
		verify(utility, PlsqlMocks.times(2)).getTime();
	}

	@Test
	@DisplayName("through a private synonym of another name: the stub answers")
	void synonym_of_another_name() {
		Raw raw = mocks.mock(Raw.class);

		when(raw.length(new byte[] { (byte) 0xAB, (byte) 0xCD })).thenReturn(BigDecimal.TEN);

		assertThat(PlsqlPackages.create(App.class, dataSource).rawLength()).isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("after the test, the synonyms point to Oracle's packages again")
	void gone_with_the_edition() throws SQLException {
		Utility utility = mocks.mock(Utility.class);
		when(utility.getTime()).thenReturn(new BigDecimal("-42"));
		Raw raw = mocks.mock(Raw.class);
		when(raw.length(new byte[] { (byte) 0xAB, (byte) 0xCD })).thenReturn(BigDecimal.TEN);
		mocks.end();
		mocks.begin();

		App app = PlsqlPackages.create(App.class, dataSource);
		assertThat(app.ticks()).isNotEqualByComparingTo("-42");
		assertThat(app.rawLength()).isEqualByComparingTo("2");
		assertThat(synonyms()).containsExactly("DBMS_UTILITY SYS.DBMS_UTILITY", "OSM_RAW SYS.UTL_RAW");
	}

	private static List<String> synonyms() throws SQLException {
		List<String> synonyms = new ArrayList<>();
		try (Connection connection = pool.getConnection();
				Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery("SELECT SYNONYM_NAME || ' ' || TABLE_OWNER || '.' || TABLE_NAME"
						+ " FROM USER_SYNONYMS ORDER BY SYNONYM_NAME")) {
			while (rows.next()) {
				synonyms.add(rows.getString(1));
			}
		}
		return synonyms;
	}
}
