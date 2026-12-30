package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * The library's own PL/SQL names Oracle's packages with their owner, {@code SYS} (#711): in a schema that has a package
 * of the same name, as a test's edition will have one for a mock of Oracle's package (#658), PL/SQL resolves a name
 * without its owner to the schema's package first, and the library's describing, reading and writing failed there.
 * Here the schema has, in its base edition, empty packages named as each of Oracle's the library uses.
 */
class OraclePackagesShadowedTest extends OracleIntegrationTest {

	private static final String SHADOWED = "PENITENT_IT_CORE_SHADOWED";

	/** Oracle's packages the library's PL/SQL uses: each has an empty namesake in {@value #SHADOWED}. */
	private static final String[] ORACLE_PACKAGES = { "DBMS_ASSERT", "DBMS_UTILITY", "DBMS_SQL", "UTL_I18N" };

	/** REC_T: ID is NOT NULL, which the library asks the compiler about. */
	record Rec(BigDecimal id, String name) {
	}

	@PlsqlPackage("SHADOWED_PKG")
	interface Shadowed {
		String echo(String value);

		String recName(Rec value);

		Map<String, String> echoTexts(Map<String, String> value);

		Map<String, String> echoNationalTexts(Map<String, String> value);
	}

	private static HikariDataSource pool;

	@BeforeAll
	static void createSchema() throws SQLException {
		createUser(SHADOWED, "CREATE SESSION, CREATE PROCEDURE");
		try (Connection connection = connectionAs(SHADOWED); Statement statement = connection.createStatement()) {
			for (String name : ORACLE_PACKAGES) {
				statement.execute("CREATE OR REPLACE PACKAGE " + name + " AS shadowed CONSTANT NUMBER := 1; END;");
			}
			statement.execute("""
					CREATE OR REPLACE PACKAGE shadowed_pkg AS
					  TYPE rec_t IS RECORD (id NUMBER NOT NULL := 0, name VARCHAR2(30));
					  TYPE texts_t IS TABLE OF VARCHAR2(30) INDEX BY VARCHAR2(30);
					  TYPE national_texts_t IS TABLE OF NVARCHAR2(30) INDEX BY VARCHAR2(30);
					  FUNCTION echo(value VARCHAR2) RETURN VARCHAR2;
					  FUNCTION rec_name(value rec_t) RETURN VARCHAR2;
					  FUNCTION echo_texts(value texts_t) RETURN texts_t;
					  FUNCTION echo_national_texts(value national_texts_t) RETURN national_texts_t;
					END;""");
			statement.execute("""
					CREATE OR REPLACE PACKAGE BODY shadowed_pkg AS
					  FUNCTION echo(value VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN value; END;
					  FUNCTION rec_name(value rec_t) RETURN VARCHAR2 IS BEGIN RETURN value.id || ':' || value.name; END;
					  FUNCTION echo_texts(value texts_t) RETURN texts_t IS BEGIN RETURN value; END;
					  FUNCTION echo_national_texts(value national_texts_t) RETURN national_texts_t IS
					  BEGIN RETURN value; END;
					END;""");
		}
		pool = newPool(SHADOWED);
	}

	@AfterAll
	static void closePool() {
		if (pool != null) {
			pool.close();
		}
	}

	private static Shadowed shadowed() {
		return PlsqlPackages.create(Shadowed.class, pool);
	}

	@Test
	@DisplayName("a routine is described and called: the dictionary's queries and NAME_RESOLVE reach Oracle's packages")
	void described_and_called() {
		assertThat(shadowed().echo("x")).isEqualTo("x");
	}

	@Test
	@DisplayName("a RECORD with a NOT NULL field: the compiler is asked about it through Oracle's DBMS_UTILITY")
	void not_null_field() {
		assertThat(shadowed().recName(new Rec(new BigDecimal("7"), "seven"))).isEqualTo("7:seven");
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 of text and of national text, sent and read through Oracle's DBMS_SQL and UTL_I18N")
	void index_by_text() {
		Map<String, String> texts = new LinkedHashMap<>();
		texts.put("a", "one");
		texts.put("b", "two");
		assertThat(shadowed().echoTexts(texts)).isEqualTo(texts);
		Map<String, String> national = new LinkedHashMap<>();
		national.put("a", "ação");
		national.put("b", "€");
		assertThat(shadowed().echoNationalTexts(national)).isEqualTo(national);
	}
}
