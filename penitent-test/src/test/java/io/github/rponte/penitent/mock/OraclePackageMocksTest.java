package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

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
 * A routine of Oracle's packages, called through its public synonym, is stubbed (#658, phase 2): the mocks compile a
 * package of the schema named as Oracle's in the test's edition, a copy whose routines call Oracle's, and compile
 * there again the units of the schema that call the package without its owner, so that they reach the copy. A routine
 * without a stub answers as Oracle's; the copy goes with the edition. A package the copy cannot stand for, or which
 * a unit the edition does not hold calls, is refused before anything is compiled.
 */
class OraclePackageMocksTest {

	private static final String ORACLE = "PENITENT_IT_MOCKS_ORACLE_COPY";

	@PlsqlPackage("DBMS_RANDOM")
	interface Random {
		BigDecimal value();
	}

	/** {@code GET_TIME} is stubbed; {@code GET_HASH_VALUE}, called by OPM_APP too, is not. */
	@PlsqlPackage("DBMS_UTILITY")
	interface Utility {
		BigDecimal getTime();
	}

	/** Calls DBMS_UTILITY without its owner, compiled before the test. */
	@PlsqlPackage("OPM_APP")
	interface App {
		BigDecimal ticks();

		BigDecimal hash(String s);
	}

	/** Declares pipelined functions, as DISPLAY. */
	@PlsqlPackage("DBMS_XPLAN")
	interface Xplan {
		String formatNumber(BigDecimal num);
	}

	/** Declares variables in its spec. */
	@PlsqlPackage("OWA_UTIL")
	interface OwaUtil {
		String getCgiEnv(String paramName);
	}

	/** Its spec uses a type no package can declare, so a copy of it does not compile. */
	@PlsqlPackage("DBMS_SQL")
	interface Sql {
		BigDecimal openCursor();
	}

	/** Called by OPM_STAMP, a trigger, which the edition does not hold. */
	@PlsqlPackage("UTL_RAW")
	interface Raw {
		BigDecimal length(byte[] r);
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchema() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		oracle.executeAsAdmin(
				"CREATE USER " + ORACLE + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + ORACLE);
		pool = TestDatabase.newPool(ORACLE);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, ORACLE);
		TestDatabase.execute(pool,
				"CREATE OR REPLACE PACKAGE opm_app AS FUNCTION ticks RETURN NUMBER;"
						+ " FUNCTION hash(s VARCHAR2) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY opm_app AS FUNCTION ticks RETURN NUMBER IS BEGIN"
						+ " RETURN DBMS_UTILITY.get_time; END;"
						+ " FUNCTION hash(s VARCHAR2) RETURN NUMBER IS BEGIN"
						+ " RETURN DBMS_UTILITY.get_hash_value(s, 1, 1000000); END; END;",
				"CREATE TABLE opm_t (n NUMBER)",
				"CREATE OR REPLACE TRIGGER opm_stamp BEFORE INSERT ON opm_t FOR EACH ROW BEGIN"
						+ " :new.n := UTL_RAW.length(HEXTORAW('ABCD')); END;");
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
	@DisplayName("a routine of Oracle's package called from Java: the stub answers")
	void called_from_java() {
		Random random = mocks.mock(Random.class);

		when(random.value()).thenReturn(new BigDecimal("7"));

		assertThat(PlsqlPackages.create(Random.class, dataSource).value()).isEqualByComparingTo("7");
	}

	@Test
	@DisplayName("a routine of Oracle's package called by a unit of the schema compiled before: the stub answers,"
			+ " and the routine without one answers as Oracle's")
	void called_from_a_unit() {
		App app = PlsqlPackages.create(App.class, dataSource);
		BigDecimal hash = app.hash("penitent");
		Utility utility = mocks.mock(Utility.class);

		when(utility.getTime()).thenReturn(new BigDecimal("42"));

		assertThat(app.ticks()).isEqualByComparingTo("42");
		assertThat(app.hash("penitent")).isEqualByComparingTo(hash);
		verify(utility).getTime();
	}

	@Test
	@DisplayName("after the test, Oracle's package answers again")
	void gone_with_the_edition() {
		Utility utility = mocks.mock(Utility.class);
		when(utility.getTime()).thenReturn(new BigDecimal("-42"));
		mocks.end();
		mocks.begin();

		assertThat(PlsqlPackages.create(App.class, dataSource).ticks()).isNotEqualByComparingTo("-42");
	}

	@Test
	@DisplayName("a package of Oracle's declaring pipelined functions: refused, naming them")
	void pipelined() {
		Xplan xplan = mocks.mock(Xplan.class);

		assertThatThrownBy(() -> when(xplan.formatNumber(BigDecimal.ONE)).thenReturn("one"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("SYS.DBMS_XPLAN is Oracle's, and a mock of it, a package of " + ORACLE
						+ " named DBMS_XPLAN in the test's edition, cannot stand for it: its spec declares pipelined"
						+ " functions, which the mocks do not call through yet (https://github.com/rponte/penitent/issues/725): ")
				.hasMessageContaining("DISPLAY")
				.hasMessageEndingWith(". Put a package of " + ORACLE + " in front of it, which the code under test"
						+ " calls, and stub that one");
	}

	@Test
	@DisplayName("a package of Oracle's declaring variables: refused, naming them")
	void variables() {
		OwaUtil owaUtil = mocks.mock(OwaUtil.class);

		assertThatThrownBy(() -> when(owaUtil.getCgiEnv("x")).thenReturn("y"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("SYS.OWA_UTIL is Oracle's, and a mock of it, a package of " + ORACLE
						+ " named OWA_UTIL in the test's edition, cannot stand for it: its spec declares variables,"
						+ " whose state a mock's own would keep apart from Oracle's (https://github.com/rponte/penitent/issues/726): ")
				.hasMessageEndingWith(". Put a package of " + ORACLE + " in front of it, which the code under test"
						+ " calls, and stub that one");
	}

	@Test
	@DisplayName("a package of Oracle's whose copy does not compile: refused, with the errors")
	void copy_not_compiling() {
		Sql sql = mocks.mock(Sql.class);

		assertThatThrownBy(() -> when(sql.openCursor()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("SYS.DBMS_SQL is Oracle's, and a mock of it, a package of " + ORACLE
						+ " named DBMS_SQL in the test's edition, does not compile there:\n  ")
				.hasMessageEndingWith("Put a package of " + ORACLE + " in front of it, which the code under test"
						+ " calls, and stub that one");
		assertThat(PlsqlPackages.create(Sql.class, dataSource).openCursor()).isNotNull();
	}

	@Test
	@DisplayName("a package of Oracle's called by a unit the edition does not hold, as a trigger: refused, naming it")
	void called_by_a_noneditioned_unit() {
		Raw raw = mocks.mock(Raw.class);

		assertThatThrownBy(() -> when(raw.length(new byte[] { 1 })).thenReturn(BigDecimal.TEN))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.UTL_RAW is Oracle's, and OPM_STAMP (TRIGGER) calls it, but " + ORACLE + " does not"
						+ " edition that kind of unit, so a call there never reaches a mock of it, which is a package of "
						+ ORACLE + " named UTL_RAW in the test's edition (https://github.com/rponte/penitent/issues/727). Put a package of " + ORACLE
						+ " in front of it, which that unit calls, and stub that one");
	}
}
