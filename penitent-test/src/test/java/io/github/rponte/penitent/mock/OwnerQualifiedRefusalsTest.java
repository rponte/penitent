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
 * A stub of another schema's package named with its owner, in a schema that {@link PlsqlMocks#prepareOtherSchema}
 * has not prepared, is refused before anything is compiled, naming what to apply for that schema (#742); and the
 * script that method applies stops, changing nothing, where Oracle would refuse to enable editions.
 */
class OwnerQualifiedRefusalsTest {

	/** The schema of the mocks. */
	private static final String MOCKS = "PENITENT_IT_MOCKS_OWNER_REF";

	/** Another schema, without editions. */
	private static final String PLAIN = "PENITENT_IT_MOCKS_OWNER_PLAIN";

	/** Another schema, whose packages a DBA editioned by hand, with no grant of the script. */
	private static final String HAND = "PENITENT_IT_MOCKS_OWNER_HAND";

	/** Another schema, whose package a public synonym points to: editions cannot be enabled there. */
	private static final String BLOCKED = "PENITENT_IT_MOCKS_OWNER_BLOCKED";

	@PlsqlPackage(value = "OQR_PLAIN", schema = PLAIN)
	interface Plain {
		BigDecimal f();
	}

	@PlsqlPackage(value = "OQR_HAND", schema = HAND)
	interface Hand {
		BigDecimal f();
	}

	private static HikariDataSource pool;
	private static DataSource dataSource;
	private static List<String> plainObjects;
	private static List<String> handObjects;

	private PlsqlMocks mocks;

	@BeforeAll
	static void createSchemas() {
		TestDatabase.pool();
		OracleUnderTest oracle = TestDatabase.oracle();
		String pw = "\"" + OracleUnderTest.PASSWORD + "\"";
		oracle.executeAsAdmin(
				"CREATE USER " + PLAIN + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE OR REPLACE PACKAGE " + PLAIN + ".oqr_plain AS FUNCTION f RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY " + PLAIN + ".oqr_plain AS FUNCTION f RETURN NUMBER IS BEGIN RETURN 1;"
						+ " END; END;",
				"CREATE USER " + HAND + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"ALTER USER " + HAND + " ENABLE EDITIONS FOR PACKAGE",
				"CREATE OR REPLACE PACKAGE " + HAND + ".oqr_hand AS FUNCTION f RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY " + HAND + ".oqr_hand AS FUNCTION f RETURN NUMBER IS BEGIN RETURN 2;"
						+ " END; END;",
				"CREATE USER " + BLOCKED + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"CREATE OR REPLACE PACKAGE " + BLOCKED + ".oqr_blocked AS FUNCTION f RETURN NUMBER; END;",
				"CREATE OR REPLACE PUBLIC SYNONYM oqr_blocked_pub FOR " + BLOCKED + ".oqr_blocked",
				"CREATE USER " + MOCKS + " IDENTIFIED BY " + pw + " QUOTA UNLIMITED ON " + oracle.defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + MOCKS,
				"GRANT EXECUTE ON " + PLAIN + ".oqr_plain TO " + MOCKS,
				"GRANT EXECUTE ON " + HAND + ".oqr_hand TO " + MOCKS);
		pool = TestDatabase.newPool(MOCKS);
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, MOCKS);
		dataSource = PlsqlMocks.wrap(pool);
		plainObjects = objectsOf(PLAIN);
		handObjects = objectsOf(HAND);
	}

	@AfterAll
	static void dropSynonym() {
		if (pool != null) {
			pool.close();
		}
		TestDatabase.oracle().executeAsAdmin("DROP PUBLIC SYNONYM oqr_blocked_pub");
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

	/** How to prepare {@code other} for the mocks, as a refusal ends. */
	private static String prepare(String other) {
		return "as a DBA, apply penitent-mock-admin-other-schema.sql, with schema " + MOCKS + " and other_schema " + other
				+ ", or call PlsqlMocks.prepareOtherSchema(admin, \"" + MOCKS + "\", \"" + other + "\")";
	}

	@Test
	@DisplayName("a schema without editions: refused, naming the script and the method for it, nothing compiled")
	void not_editioned() {
		Plain plain = mocks.mock(Plain.class);

		assertThatThrownBy(() -> when(plain.f()).thenReturn(BigDecimal.TEN))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(PLAIN + ".OQR_PLAIN is a package of the schema " + PLAIN + ", and the interface names it with"
						+ " its owner, " + PLAIN + ", so a call there never reaches a mock of it unless the mocks replace"
						+ " its body in the test's edition, and " + PLAIN + " does not edition its packages, so that would"
						+ " replace it for good. Call it through a synonym, without its owner, in the interface's"
						+ " @PlsqlPackage, leaving the schema out, and stub it again; or, on a test database, let the mocks"
						+ " replace it in the test's edition: " + prepare(PLAIN) + ", which enables editions in " + PLAIN
						+ " for good and lets " + MOCKS + " create or replace code in any schema");
		assertThat(PlsqlPackages.create(Plain.class, dataSource).f()).isEqualByComparingTo("1");
		assertThat(objectsOf(PLAIN)).isEqualTo(plainObjects);
	}

	@Test
	@DisplayName("a schema editioned by hand, the schema of the mocks without CREATE ANY PROCEDURE: refused, naming it")
	void without_create_any_procedure() {
		Hand hand = mocks.mock(Hand.class);

		assertThatThrownBy(() -> when(hand.f()).thenReturn(BigDecimal.TEN))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(HAND + ".OQR_HAND is a package of the schema " + HAND + ", and the interface names it with"
						+ " its owner, " + HAND + ", so the mocks replace its body in the test's edition, under " + HAND
						+ ", which needs CREATE ANY PROCEDURE, and " + MOCKS + " lacks it. On a test database, "
						+ prepare(HAND) + ", and stub it again");
		assertThat(PlsqlPackages.create(Hand.class, dataSource).f()).isEqualByComparingTo("2");
		assertThat(objectsOf(HAND)).isEqualTo(handObjects);
	}

	@Test
	@DisplayName("a schema editioned by hand, without EXECUTE on PENITENT_MOCK: refused, naming it")
	void without_execute_on_penitent_mock() {
		TestDatabase.oracle().executeAsAdmin("GRANT CREATE ANY PROCEDURE TO " + MOCKS);
		try {
			Hand hand = mocks.mock(Hand.class);

			assertThatThrownBy(() -> when(hand.f()).thenReturn(BigDecimal.TEN))
					.isInstanceOf(IllegalStateException.class)
					.hasMessage(HAND + ".OQR_HAND is a package of the schema " + HAND + ", and the interface names it"
							+ " with its owner, " + HAND + ", so the mocks replace its body in the test's edition, under "
							+ HAND + ", where it records its calls through " + MOCKS + ".PENITENT_MOCK, and " + HAND
							+ " lacks EXECUTE on it. On a test database, " + prepare(HAND) + ", and stub it again");
			assertThat(PlsqlPackages.create(Hand.class, dataSource).f()).isEqualByComparingTo("2");
			assertThat(objectsOf(HAND)).isEqualTo(handObjects);
		} finally {
			TestDatabase.oracle().executeAsAdmin("REVOKE CREATE ANY PROCEDURE FROM " + MOCKS);
		}
	}

	@Test
	@DisplayName("prepareOtherSchema on a schema a public synonym depends on: stopped, naming it, nothing changed")
	void prepare_blocked() throws SQLException {
		assertThatThrownBy(() -> PlsqlMocks.prepareOtherSchema(TestDatabase.adminPool(), MOCKS, BLOCKED))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin-other-schema.sql: cannot enable editions for PACKAGE in "
						+ BLOCKED)
				.hasMessageContaining("PUBLIC.OQR_BLOCKED_PUB, a public synonym for " + BLOCKED + ".OQR_BLOCKED");
		assertThat(values(TestDatabase.adminPool(), "SELECT OBJECT_TYPE FROM DBA_EDITIONED_TYPES WHERE SCHEMA = '"
				+ BLOCKED + "'")).isEmpty();
		assertThat(values(TestDatabase.adminPool(), "SELECT PRIVILEGE FROM DBA_SYS_PRIVS WHERE GRANTEE = '" + MOCKS
				+ "' AND PRIVILEGE = 'CREATE ANY PROCEDURE'")).isEmpty();
		assertThat(values(TestDatabase.adminPool(), "SELECT PRIVILEGE FROM DBA_TAB_PRIVS WHERE GRANTEE = '" + BLOCKED
				+ "' AND OWNER = '" + MOCKS + "'")).isEmpty();
	}

	/** {@code owner}'s objects, in every edition, with their status. */
	private static List<String> objectsOf(String owner) {
		try {
			return values(TestDatabase.adminPool(), "SELECT OBJECT_NAME || ' ' || OBJECT_TYPE || ' ' || EDITION_NAME"
					+ " || ' ' || STATUS || ' ' || TO_CHAR(LAST_DDL_TIME, 'YYYY-MM-DD HH24:MI:SS') FROM DBA_OBJECTS_AE"
					+ " WHERE OWNER = '" + owner + "' ORDER BY 1");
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
