package io.github.rponte.penitent.mock;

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
 * A stub of a routine of Oracle's packages is refused, for the most specific reason (#658, phase 1): its spec is
 * wrapped; something names the package with its owner, the interface or a unit of the schema, in a call or only in a
 * type; the schema has a private synonym of its name that it does not edition; or, otherwise, Oracle's packages are
 * not stubbed yet. Nothing is compiled, and the real package answers.
 */
class OraclePackageRefusalsTest {

	private static final String ORACLE = "PENITENT_IT_MOCKS_ORACLE";

	@PlsqlPackage("DBMS_SESSION")
	interface Session {
		String uniqueSessionId();
	}

	@PlsqlPackage(value = "DBMS_SESSION", schema = "SYS")
	interface SysSession {
		String uniqueSessionId();
	}

	/** Called by OPR_RANDOM with its owner. */
	@PlsqlPackage("DBMS_RANDOM")
	interface Random {
		BigDecimal value();
	}

	/** Named with its owner only in a type, by OPR_TYPED, which calls it without. */
	@PlsqlPackage("DBMS_UTILITY")
	interface Utility {
		BigDecimal getTime();
	}

	/** Reached through a private synonym of the schema, which does not edition its synonyms. */
	@PlsqlPackage("DBMS_OUTPUT")
	interface Output {
		void putLine(String a);
	}

	/** Its spec is wrapped, and every user may run it, from 12.2 on. */
	@PlsqlPackage("DBMS_STATS_ADVISOR")
	interface StatsAdvisor {
		String createTask(String taskName);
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
				"CREATE OR REPLACE PACKAGE opr_random AS FUNCTION f RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY opr_random AS FUNCTION f RETURN NUMBER IS BEGIN"
						+ " RETURN SYS.DBMS_RANDOM.value; END; END;",
				"CREATE OR REPLACE PACKAGE opr_typed AS FUNCTION f RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY opr_typed AS FUNCTION f RETURN NUMBER IS l SYS.DBMS_UTILITY.UNCL_ARRAY;"
						+ " BEGIN RETURN DBMS_UTILITY.get_time; END; END;",
				"CREATE SYNONYM dbms_output FOR SYS.DBMS_OUTPUT");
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
	@DisplayName("a package of Oracle's called through its public synonym: not stubbed yet")
	void not_yet() {
		Session session = mocks.mock(Session.class);

		assertThatThrownBy(() -> when(session.uniqueSessionId()).thenReturn("stubbed"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.DBMS_SESSION is Oracle's, and the mocks do not stub Oracle's packages yet. Stub instead"
						+ " the routine of " + ORACLE + " that calls it");
		assertThat(PlsqlPackages.create(Session.class, dataSource).uniqueSessionId()).isNotEqualTo("stubbed");
	}

	@Test
	@DisplayName("an interface naming Oracle's package with its owner: refused, a call through it never reaches a mock")
	void interface_with_owner() {
		SysSession session = mocks.mock(SysSession.class);

		assertThatThrownBy(() -> when(session.uniqueSessionId()).thenReturn("stubbed"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.DBMS_SESSION is Oracle's, and the interface names it with its owner, SYS, so a call"
						+ " there never reaches a mock of it, which is a package of " + ORACLE + " named DBMS_SESSION in"
						+ " the test's edition. Name it without its owner, as DBMS_SESSION, leaving the schema out of the"
						+ " interface's @PlsqlPackage, and stub it again");
	}

	@Test
	@DisplayName("a unit of the schema calling Oracle's package with its owner: refused, naming the unit")
	void unit_calling_with_owner() {
		Random random = mocks.mock(Random.class);

		assertThatThrownBy(() -> when(random.value()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.DBMS_RANDOM is Oracle's, and OPR_RANDOM (PACKAGE BODY) names it with its owner, SYS, so"
						+ " a call there never reaches a mock of it, which is a package of " + ORACLE + " named"
						+ " DBMS_RANDOM in the test's edition. Name it without its owner, as DBMS_RANDOM, in that unit,"
						+ " in calls and types alike, which the dictionary does not tell apart, and stub it again");
	}

	@Test
	@DisplayName("a unit of the schema naming Oracle's package with its owner only in a type: refused alike")
	void unit_typing_with_owner() {
		Utility utility = mocks.mock(Utility.class);

		assertThatThrownBy(() -> when(utility.getTime()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("SYS.DBMS_UTILITY is Oracle's, and OPR_TYPED (PACKAGE BODY) names it with its"
						+ " owner, SYS");
	}

	@Test
	@DisplayName("a private synonym of the schema, which does not edition its synonyms, named as Oracle's package: refused")
	void private_synonym_not_editioned() {
		Output output = mocks.mock(Output.class);

		assertThatThrownBy(() -> PlsqlMocks.doNothing().when(output).putLine("x"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.DBMS_OUTPUT is Oracle's, and " + ORACLE + " has a private synonym DBMS_OUTPUT, which a"
						+ " mock of it would have to replace in the test's edition; " + ORACLE + " does not edition its"
						+ " synonyms, so the synonym would change for every session, for good. On a test database, a DBA"
						+ " can run ALTER USER " + ORACLE + " ENABLE EDITIONS FOR SYNONYM, which cannot be undone and"
						+ " rules out some objects using the schema's synonyms afterwards, or drop the synonym");
	}

	@Test
	@DisplayName("a package of Oracle's whose spec is wrapped: refused, pointing to a package of the schema in front of it")
	void wrapped_spec() {
		StatsAdvisor advisor = mocks.mock(StatsAdvisor.class);

		assertThatThrownBy(() -> when(advisor.createTask("t")).thenReturn("stubbed"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("SYS.DBMS_STATS_ADVISOR is Oracle's, and its spec is wrapped, so the mocks cannot declare a package"
						+ " like it in " + ORACLE + ". Put a package of " + ORACLE + " in front of it, which the code"
						+ " under test calls, and stub that one");
	}
}
