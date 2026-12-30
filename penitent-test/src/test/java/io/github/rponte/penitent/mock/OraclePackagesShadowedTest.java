package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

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
 * The mocks' own PL/SQL names Oracle's packages with their owner, {@code SYS} (#711): in a schema that has a package of
 * the same name, as a test's edition will have one for a mock of Oracle's package (#658), PL/SQL resolves a name
 * without its owner to the schema's package first, and the code a stub generates, and the edition's change, failed
 * there. Here the schema of the mocks has, in its base edition, empty packages named as each of Oracle's the mocks use.
 */
class OraclePackagesShadowedTest {

	private static final String SHADOWED = "PENITENT_IT_MOCKS_SHADOWED";

	/** Oracle's packages the mocks' PL/SQL uses: each has an empty namesake in {@value #SHADOWED}. */
	private static final String[] ORACLE_PACKAGES = { "DBMS_LOB", "UTL_RAW", "UTL_I18N", "DBMS_SESSION" };

	/** REC_T, with a RAW, which a stub matches as JSON. */
	record Rec(BigDecimal id, String name, byte[] bytes) {
	}

	@PlsqlPackage("SHADOWED_PKG")
	interface Shadowed {
		BigDecimal textLength(String value);

		BigDecimal rawLength(byte[] value);

		String national(String value);

		String recName(Rec value);
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchema() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		oracle.executeAsAdmin(
				"CREATE USER " + SHADOWED + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
						+ oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + SHADOWED);
		pool = TestDatabase.newPool(SHADOWED);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, SHADOWED);
		for (String name : ORACLE_PACKAGES) {
			TestDatabase.execute(pool, "CREATE OR REPLACE PACKAGE " + name + " AS shadowed CONSTANT NUMBER := 1; END;");
		}
		TestDatabase.execute(pool, """
				CREATE OR REPLACE PACKAGE shadowed_pkg AS
				  TYPE rec_t IS RECORD (id NUMBER, name VARCHAR2(30), bytes RAW(16));
				  FUNCTION text_length(value CLOB) RETURN NUMBER;
				  FUNCTION raw_length(value RAW) RETURN NUMBER;
				  FUNCTION national(value NVARCHAR2) RETURN NVARCHAR2;
				  FUNCTION rec_name(value rec_t) RETURN VARCHAR2;
				END;""", """
				CREATE OR REPLACE PACKAGE BODY shadowed_pkg AS
				  FUNCTION text_length(value CLOB) RETURN NUMBER IS BEGIN RETURN -1; END;
				  FUNCTION raw_length(value RAW) RETURN NUMBER IS BEGIN RETURN -1; END;
				  FUNCTION national(value NVARCHAR2) RETURN NVARCHAR2 IS BEGIN RETURN 'real'; END;
				  FUNCTION rec_name(value rec_t) RETURN VARCHAR2 IS BEGIN RETURN 'real'; END;
				END;""");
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
	@DisplayName("a CLOB, a RAW, an NVARCHAR2 and a RECORD with a RAW: stubbed, matched, recorded and verified")
	void stubbed_and_verified() {
		Shadowed mock = mocks.mock(Shadowed.class);
		byte[] bytes = "bytes".getBytes(StandardCharsets.US_ASCII);
		Rec rec = new Rec(BigDecimal.ONE, "one", bytes);
		when(mock.textLength("a text")).thenReturn(new BigDecimal("6"));
		when(mock.rawLength(bytes)).thenReturn(new BigDecimal("5"));
		when(mock.national("ação €")).thenReturn("stubbed");
		when(mock.recName(rec)).thenReturn("stubbed one");

		Shadowed shadowed = PlsqlPackages.create(Shadowed.class, dataSource);
		assertThat(shadowed.textLength("a text")).isEqualByComparingTo("6");
		assertThat(shadowed.rawLength(bytes)).isEqualByComparingTo("5");
		assertThat(shadowed.national("ação €")).isEqualTo("stubbed");
		assertThat(shadowed.recName(rec)).isEqualTo("stubbed one");

		verify(mock).textLength("a text");
		verify(mock).rawLength(bytes);
		verify(mock).national("ação €");
		verify(mock).recName(rec);
	}

	@Test
	@DisplayName("a second test's edition, entered by the same pool: its connections change edition again")
	void next_edition() {
		Shadowed mock = mocks.mock(Shadowed.class);
		when(mock.national("x")).thenReturn("first");
		Shadowed shadowed = PlsqlPackages.create(Shadowed.class, dataSource);
		assertThat(shadowed.national("x")).isEqualTo("first");
		mocks.end();

		mocks.begin();
		assertThat(shadowed.national("x")).isEqualTo("real");
	}
}
