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
 * A routine of another schema's package, called without its owner through a synonym, is stubbed as one of Oracle's
 * packages is (#737): through a private synonym of a schema that editions its synonyms, the synonym is replaced in the
 * test's edition, pointing to a copy of the package named by the mocks; through a public synonym, the copy takes the
 * synonym's name, and the schema's units calling it are compiled again there. Nothing is created or changed in the
 * other schema, which does not edition its packages. Called with its owner, or from a copy that would resolve a name
 * of its spec to another object than the package does, it is refused before anything is left compiled.
 */
class OtherSchemaMocksTest {

	/** The schema of the mocks, which editions its synonyms. */
	private static final String MOCKS = "PENITENT_IT_MOCKS_OTHER";

	/** The other schema, without editions, whose packages are stubbed. */
	private static final String TARGET = "PENITENT_IT_MOCKS_OTHER_TARGET";

	/** Through the private synonym OSO_RATES_SYN; LABEL takes a column's %TYPE of its own schema. */
	@PlsqlPackage("OSO_RATES_SYN")
	interface Rates {
		BigDecimal getRate(String pFrom);

		String label(String pCode);
	}

	/** Through its public synonym, OSO_PUB. */
	@PlsqlPackage("OSO_PUB")
	interface Pub {
		BigDecimal getRate();
	}

	/** Calls the other schema's packages through the synonyms, compiled before the test. */
	@PlsqlPackage("OSO_APP")
	interface App {
		BigDecimal rate();

		String label(String code);

		BigDecimal pub();
	}

	/** Named with its owner here, and by OSO_DIRECT_CALLER. */
	@PlsqlPackage(value = "OSO_DIRECT", schema = TARGET)
	interface Direct {
		BigDecimal getRate();
	}

	/** Its spec names OSO_NAMES without its owner, a table of its schema, which the schema of the mocks has too. */
	@PlsqlPackage("OSO_SHADOWED")
	interface Shadowed {
		String label(String pName);
	}

	@PlsqlPackage("OSO_WRAPPED")
	interface Wrapped {
		BigDecimal f();
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;
	private static List<String> targetObjects;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchemas() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		String pw = "\"" + OracleUnderTest.PASSWORD + "\"";
		oracle.executeAsAdmin(
				"CREATE USER " + TARGET + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE TABLE " + TARGET + ".oso_codes (code VARCHAR2(10))",
				"CREATE TABLE " + TARGET + ".oso_names (name VARCHAR2(10))",
				"CREATE OR REPLACE PACKAGE " + TARGET + ".oso_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN NUMBER;"
						+ " FUNCTION label(p_code oso_codes.code%TYPE) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".oso_rates AS FUNCTION get_rate(p_from VARCHAR2) RETURN"
						+ " NUMBER IS BEGIN RETURN 2; END; FUNCTION label(p_code oso_codes.code%TYPE) RETURN VARCHAR2 IS"
						+ " BEGIN RETURN 'L' || p_code; END; END;",
				"CREATE OR REPLACE PACKAGE " + TARGET + ".oso_pub AS FUNCTION get_rate RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".oso_pub AS FUNCTION get_rate RETURN NUMBER IS BEGIN"
						+ " RETURN 3; END; END;",
				"CREATE OR REPLACE PUBLIC SYNONYM oso_pub FOR " + TARGET + ".oso_pub",
				"CREATE OR REPLACE PACKAGE " + TARGET + ".oso_direct AS FUNCTION get_rate RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".oso_direct AS FUNCTION get_rate RETURN NUMBER IS BEGIN"
						+ " RETURN 4; END; END;",
				"CREATE OR REPLACE PACKAGE " + TARGET + ".oso_shadowed AS FUNCTION label(p_name oso_names.name%TYPE)"
						+ " RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".oso_shadowed AS FUNCTION label(p_name"
						+ " oso_names.name%TYPE) RETURN VARCHAR2 IS BEGIN RETURN 'S' || p_name; END; END;",
				"BEGIN DBMS_DDL.CREATE_WRAPPED('CREATE OR REPLACE PACKAGE " + TARGET + ".oso_wrapped AS FUNCTION f"
						+ " RETURN NUMBER; END;'); END;",
				"CREATE OR REPLACE PACKAGE BODY " + TARGET + ".oso_wrapped AS FUNCTION f RETURN NUMBER IS BEGIN"
						+ " RETURN 5; END; END;",
				"CREATE USER " + MOCKS + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + MOCKS);
		for (String granted : new String[] { "oso_rates", "oso_pub", "oso_direct", "oso_shadowed", "oso_wrapped" }) {
			oracle.executeAsAdmin("GRANT EXECUTE ON " + TARGET + "." + granted + " TO " + MOCKS);
		}
		oracle.executeAsAdmin("GRANT SELECT ON " + TARGET + ".oso_codes TO " + MOCKS,
				"GRANT SELECT ON " + TARGET + ".oso_names TO " + MOCKS);
		pool = TestDatabase.newPool(MOCKS);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, MOCKS);
		oracle.executeAsAdmin("ALTER USER " + MOCKS + " ENABLE EDITIONS FOR SYNONYM");
		TestDatabase.execute(pool,
				// a table named as one of the other schema's, of another type
				"CREATE TABLE oso_names (name NUMBER)",
				"CREATE SYNONYM oso_rates_syn FOR " + TARGET + ".oso_rates",
				"CREATE SYNONYM oso_shadowed FOR " + TARGET + ".oso_shadowed",
				"CREATE SYNONYM oso_wrapped FOR " + TARGET + ".oso_wrapped",
				"CREATE OR REPLACE PACKAGE oso_app AS FUNCTION rate RETURN NUMBER;"
						+ " FUNCTION label(code VARCHAR2) RETURN VARCHAR2; FUNCTION pub RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY oso_app AS"
						+ " FUNCTION rate RETURN NUMBER IS BEGIN RETURN oso_rates_syn.get_rate('X'); END;"
						+ " FUNCTION label(code VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN oso_rates_syn.label(code); END;"
						+ " FUNCTION pub RETURN NUMBER IS BEGIN RETURN oso_pub.get_rate; END; END;",
				"CREATE OR REPLACE PACKAGE oso_direct_caller AS FUNCTION rate RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY oso_direct_caller AS FUNCTION rate RETURN NUMBER IS BEGIN"
						+ " RETURN " + TARGET + ".oso_direct.get_rate; END; END;");
		dataSource = PlsqlMocks.wrap(pool);
		targetObjects = targetObjects();
	}

	@AfterAll
	static void dropSynonym() {
		if (pool != null) {
			pool.close();
		}
		TestDatabase.oracle().executeAsAdmin("DROP PUBLIC SYNONYM oso_pub");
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
	@DisplayName("through a private synonym: the stub answers, from Java and from a unit compiled before, and the routine"
			+ " without one answers as the other schema's")
	void through_a_private_synonym() {
		App app = PlsqlPackages.create(App.class, dataSource);
		assertThat(app.rate()).isEqualByComparingTo("2");
		Rates rates = mocks.mock(Rates.class);

		when(rates.getRate("X")).thenReturn(new BigDecimal("42"));

		assertThat(PlsqlPackages.create(Rates.class, dataSource).getRate("X")).isEqualByComparingTo("42");
		assertThat(app.rate()).isEqualByComparingTo("42");
		assertThat(app.label("7")).isEqualTo("L7");
		verify(rates, PlsqlMocks.times(2)).getRate("X");
	}

	@Test
	@DisplayName("a routine taking a column's %TYPE of the other schema: the stub answers")
	void type_of_the_other_schema() {
		Rates rates = mocks.mock(Rates.class);

		when(rates.label("7")).thenReturn("stubbed");

		assertThat(PlsqlPackages.create(App.class, dataSource).label("7")).isEqualTo("stubbed");
	}

	@Test
	@DisplayName("through a public synonym: the stub answers, from Java and from a unit compiled before")
	void through_a_public_synonym() {
		App app = PlsqlPackages.create(App.class, dataSource);
		assertThat(app.pub()).isEqualByComparingTo("3");
		Pub pub = mocks.mock(Pub.class);

		when(pub.getRate()).thenReturn(new BigDecimal("43"));

		assertThat(PlsqlPackages.create(Pub.class, dataSource).getRate()).isEqualByComparingTo("43");
		assertThat(app.pub()).isEqualByComparingTo("43");
	}

	@Test
	@DisplayName("after the test, the other schema's packages answer again, the synonym pointing to them, and nothing"
			+ " was created in the other schema")
	void gone_with_the_edition() throws SQLException {
		when(mocks.mock(Rates.class).getRate("X")).thenReturn(new BigDecimal("-42"));
		when(mocks.mock(Pub.class).getRate()).thenReturn(new BigDecimal("-43"));
		assertThat(targetObjects()).isEqualTo(targetObjects);
		mocks.end();
		mocks.begin();

		App app = PlsqlPackages.create(App.class, dataSource);
		assertThat(app.rate()).isEqualByComparingTo("2");
		assertThat(app.pub()).isEqualByComparingTo("3");
		assertThat(values(pool, "SELECT TABLE_OWNER || '.' || TABLE_NAME FROM USER_SYNONYMS WHERE SYNONYM_NAME ="
				+ " 'OSO_RATES_SYN'")).containsExactly(TARGET + ".OSO_RATES");
		assertThat(targetObjects()).isEqualTo(targetObjects);
	}

	@Test
	@DisplayName("named with its owner, by the interface and by a unit of the schema: refused, nothing compiled")
	void with_its_owner() {
		Direct direct = mocks.mock(Direct.class);

		assertThatThrownBy(() -> when(direct.getRate()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(TARGET + ".OSO_DIRECT is a package of the schema " + TARGET + ", and the interface, and"
						+ " OSO_DIRECT_CALLER (PACKAGE BODY) name it with its owner, " + TARGET + ", so a call there never"
						+ " reaches a mock of it unless the mocks replace its body in the test's edition, and " + TARGET
						+ " does not edition its packages, so that would replace it for good. Call it through a synonym,"
						+ " without its owner, in the interface's @PlsqlPackage, leaving the schema out, and in that unit,"
						+ " in calls and types alike, which the dictionary does not tell apart, and stub it again; or, on a"
						+ " test database, let the mocks replace it in the test's edition: as a DBA, apply"
						+ " penitent-mock-admin-other-schema.sql, with schema " + MOCKS + " and other_schema " + TARGET
						+ ", or call PlsqlMocks.prepareOtherSchema(admin, \"" + MOCKS + "\", \"" + TARGET + "\"), which enables"
						+ " editions in " + TARGET + " for good and lets " + MOCKS + " create or replace code in any schema");
		assertThat(PlsqlPackages.create(Direct.class, dataSource).getRate()).isEqualByComparingTo("4");
	}

	@Test
	@DisplayName("a spec naming, without its owner, a table the schema of the mocks has too: refused, nothing left")
	void name_resolved_in_the_schema_of_the_mocks() throws SQLException {
		Shadowed shadowed = mocks.mock(Shadowed.class);

		assertThatThrownBy(() -> when(shadowed.label("7")).thenReturn("x"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(TARGET + ".OSO_SHADOWED is a package of the schema " + TARGET + ", and a mock of it, a"
						+ " package of " + MOCKS + " that the synonym OSO_SHADOWED points to in the test's edition, cannot"
						+ " stand for it: its spec names OSO_NAMES, which is " + TARGET + ".OSO_NAMES (TABLE) there and "
						+ MOCKS + ".OSO_NAMES (TABLE) in the mock. Put a package of " + MOCKS + " in front of it, which"
						+ " the code under test calls, and stub that one");
		assertThat(PlsqlPackages.create(Shadowed.class, dataSource).label("7")).isEqualTo("S7");
		assertThat(values(pool, "SELECT OBJECT_NAME || ' ' || OBJECT_TYPE FROM USER_OBJECTS_AE WHERE"
				// a drop in an edition leaves a NON-EXISTENT row there, which goes with it
				+ " OBJECT_NAME LIKE 'PENITENT_COPY%' AND OBJECT_TYPE <> 'NON-EXISTENT'"))
				.isEmpty();
	}

	@Test
	@DisplayName("a wrapped spec: refused")
	void wrapped() {
		Wrapped wrapped = mocks.mock(Wrapped.class);

		assertThatThrownBy(() -> when(wrapped.f()).thenReturn(BigDecimal.TEN))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(TARGET + ".OSO_WRAPPED is a package of the schema " + TARGET + ", and its spec is wrapped,"
						+ " so the mocks cannot declare a package like it in " + MOCKS + ". Put a package of " + MOCKS
						+ " in front of it, which the code under test calls, and stub that one");
	}

	/** The other schema's objects, in every edition, with their status. */
	private static List<String> targetObjects() {
		try {
			return values(TestDatabase.adminPool(), "SELECT OBJECT_NAME || ' ' || OBJECT_TYPE || ' ' || EDITION_NAME"
					+ " || ' ' || STATUS || ' ' || TO_CHAR(LAST_DDL_TIME, 'YYYY-MM-DD HH24:MI:SS') FROM DBA_OBJECTS_AE"
					+ " WHERE OWNER = '" + TARGET + "' ORDER BY 1");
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
