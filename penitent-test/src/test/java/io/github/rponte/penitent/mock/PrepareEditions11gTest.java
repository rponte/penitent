package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.mock.PrepareEditionsTest.Schema;
import io.github.rponte.penitent.mock.internal.Scripts;

/**
 * {@link PlsqlMocks#prepare} on Oracle 11.2, legacy, supported on a best-effort basis, through
 * {@code penitent-mock-admin-11g.sql} (#454). {@code ENABLE EDITIONS} has no {@code FOR} there: it editions every
 * editionable type at once, object types and synonyms included, and Oracle refuses an object without editions that
 * depends on one with them (ORA-38819), which is more often in the way there, as a table whose column is of the
 * schema's own object type; and a user who owns a type evolved by {@code ALTER TYPE} (ORA-38820). The script refuses
 * both before changing the schema, naming each object and what to do, and never uses {@code FORCE}, which would leave
 * such a table unreadable. An object type of another schema, without editions, is not in the way.
 *
 * <p>Each test has a schema of its own, as {@code ENABLE EDITIONS} cannot be undone. On 11.2 the schema reads whether
 * it has editions from its own objects' {@code EDITION_NAME}, as the mocks do.
 */
class PrepareEditions11gTest {

	@PlsqlPackage("RATES_PKG")
	interface RatesPkg {
		BigDecimal rate();
	}

	/** The same package, through its synonym. */
	@PlsqlPackage("RATES")
	interface Rates {
		BigDecimal rate();
	}

	@BeforeAll
	static void onOracle11g() {
		Assumptions.assumeTrue(TestDatabase.oracle().majorVersion() < 12, "Oracle 11.2 only");
	}

	@AfterEach
	void closePools() {
		PrepareEditionsTest.closeSchemaPools();
	}

	@Test
	@DisplayName("packages, a private synonym for one, a function and an object type no table uses: every one"
			+ " editioned, still valid, and a stub answering through the synonym")
	void prepared() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;",
				"CREATE SYNONYM rates FOR rates_pkg",
				"CREATE PACKAGE quotes AS FUNCTION total RETURN NUMBER; END quotes;",
				"CREATE PACKAGE BODY quotes AS FUNCTION total RETURN NUMBER IS BEGIN RETURN rates.rate * 10; END;"
						+ " END quotes;",
				"CREATE FUNCTION tax_rate RETURN NUMBER IS BEGIN RETURN 0.1; END tax_rate;",
				"CREATE TYPE money_t AS OBJECT (v NUMBER)");

		// act
		schema.prepare();

		// assert
		assertThat(editioned(schema)).contains("RATES_PKG PACKAGE", "RATES_PKG PACKAGE BODY", "RATES SYNONYM",
				"QUOTES PACKAGE BODY", "TAX_RATE FUNCTION", "MONEY_T TYPE");
		assertThat(schema.invalidObjects()).isEmpty();
		assertThat(schema.list("SELECT privilege FROM session_privs WHERE privilege LIKE '% EDITION'"))
				.containsExactlyInAnyOrder("CREATE ANY EDITION", "DROP ANY EDITION");

		DataSource wrapped = PlsqlMocks.wrap(schema.pool());
		try (PlsqlMocks mocks = PlsqlMocks.on(wrapped)) {
			mocks.begin();
			when(mocks.mock(RatesPkg.class).rate()).thenReturn(new BigDecimal("2"));
			assertThat(PlsqlPackages.create(Rates.class, wrapped).rate()).isEqualByComparingTo("2");
		}
	}

	@Test
	@DisplayName("prepare applied again on a prepared schema: nothing changes")
	void applied_again() {
		// arrange
		Schema schema = Schema.create();
		schema.execute("CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");
		schema.prepare();

		// act
		schema.prepare();

		// assert
		assertThat(editioned(schema)).contains("RATES_PKG PACKAGE");
		assertThat(schema.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("a table whose column is of the schema's own object type: refused before any change, saying to"
			+ " create the type in a schema without editions; the table still readable")
	void a_table_of_its_own_object_type() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE TYPE price_t AS OBJECT (v NUMBER)",
				"CREATE TABLE prices (p price_t)",
				"INSERT INTO prices VALUES (price_t(1))",
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin-11g.sql: cannot enable editions for " + schema.name()
						+ ": Oracle 11.2 editions every editionable type at once, object types included")
				.hasMessageContaining("ORA-38819")
				.hasMessageContaining(schema.name() + ".PRICES, a table that uses " + schema.name() + ".PRICE_T, an"
						+ " object type, which Oracle 11.2 editions with everything else: create the type in a schema"
						+ " without editions, and use it from there")
				.hasMessageContaining("FORCE is not used")
				.hasMessageContaining("Nothing was changed");
		assertThat(editioned(schema)).isEmpty();
		assertThat(schema.invalidObjects()).isEmpty();
		assertThat(schema.list("SELECT TO_CHAR(COUNT(*)) FROM prices")).containsExactly("1");
	}

	@Test
	@DisplayName("a table whose column is of another schema's object type, without editions: prepared, the table"
			+ " readable, and a new table of the type still created")
	void a_table_of_another_schemas_object_type() {
		// arrange
		Schema schema = Schema.create();
		Schema types = Schema.create();
		types.execute("CREATE TYPE price_t AS OBJECT (v NUMBER)", "GRANT EXECUTE ON price_t TO " + schema.name());
		schema.execute(
				"CREATE TABLE prices (p " + types.name() + ".price_t)",
				"INSERT INTO prices VALUES (" + types.name() + ".price_t(1))",
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		// act
		schema.prepare();

		// assert
		assertThat(editioned(schema)).contains("RATES_PKG PACKAGE");
		assertThat(schema.invalidObjects()).isEmpty();
		assertThat(schema.list("SELECT TO_CHAR(COUNT(*)) FROM prices")).containsExactly("1");
		schema.execute("CREATE TABLE more_prices (p " + types.name() + ".price_t)");
	}

	@Test
	@DisplayName("a public synonym for one of the schema's packages: refused before any change, saying what to do")
	void a_public_synonym() {
		// arrange
		Schema schema = Schema.create();
		schema.execute("CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");
		// within the 30 bytes of a name on Oracle 11.2, which gives a longer one a name of its own
		String publicSynonym = "PENITENT_IT_RATES_" + System.nanoTime() % 100_000;
		TestDatabase.oracle().executeAsAdmin("CREATE PUBLIC SYNONYM " + publicSynonym + " FOR " + schema.name()
				+ ".rates_pkg");
		try {
			// act, assert
			assertThatThrownBy(schema::prepare)
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith("penitent-mock-admin-11g.sql: cannot enable editions for " + schema.name())
					.hasMessageContaining("PUBLIC." + publicSynonym + ", a public synonym for " + schema.name()
							+ ".RATES_PKG: a public synonym is never editioned; drop it, or replace it with private"
							+ " synonyms in the schemas that use it");
			assertThat(editioned(schema)).isEmpty();
			assertThat(schema.invalidObjects()).isEmpty();
		} finally {
			TestDatabase.oracle().executeAsAdmin("DROP PUBLIC SYNONYM " + publicSynonym);
		}
	}

	@Test
	@DisplayName("a package of another schema, without editions, that calls one of the schema's: refused, naming it")
	void another_schemas_package() {
		// arrange
		Schema schema = Schema.create();
		Schema other = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;",
				"GRANT EXECUTE ON rates_pkg TO " + other.name());
		other.execute(
				"CREATE PACKAGE quotes AS FUNCTION total RETURN NUMBER; END quotes;",
				"CREATE PACKAGE BODY quotes AS FUNCTION total RETURN NUMBER IS BEGIN RETURN " + schema.name()
						+ ".rates_pkg.rate * 10; END; END quotes;");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining(other.name() + ".QUOTES, a package body of another schema that depends on "
						+ schema.name() + ".RATES_PKG: enable editions for " + other.name() + " first, or make it not"
						+ " depend on " + schema.name() + ".RATES_PKG");
		assertThat(editioned(schema)).isEmpty();
		assertThat(other.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("an object type evolved by ALTER TYPE: refused before any change, naming it (ORA-38820)")
	void an_evolved_type() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE TYPE agent_t AS OBJECT (name VARCHAR2(30))",
				"ALTER TYPE agent_t ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE",
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin-11g.sql: cannot enable editions for " + schema.name())
				.hasMessageContaining("ORA-38820")
				.hasMessageContaining("  - " + schema.name() + ".AGENT_T")
				.hasMessageContaining("ALTER TYPE ... RESET");
		assertThat(editioned(schema)).isEmpty();
		assertThat(schema.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("penitent-mock-admin.sql, for 12.1 and later, refused on 11.2 before any change, naming the 11g"
			+ " script, grants included")
	void the_main_script_refused() {
		// arrange
		Schema schema = Schema.create();
		schema.execute("CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		// act, assert
		assertThatThrownBy(() -> Scripts.apply(Scripts.ADMIN, TestDatabase.adminPool(), schema.name()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin.sql is for Oracle 12.1 and later, and this database is"
						+ " Oracle 11.2, legacy")
				.hasMessageContaining("apply penitent-mock-admin-11g.sql instead")
				.hasMessageContaining("Nothing was changed");
		assertThat(editioned(schema)).isEmpty();
		assertThat(schema.list("SELECT privilege FROM user_sys_privs WHERE privilege LIKE '% EDITION'")).isEmpty();
	}

	/** The schema's objects that have an edition, as {@code NAME TYPE}: none before {@code ENABLE EDITIONS}. */
	private static java.util.List<String> editioned(Schema schema) {
		return schema.list("SELECT object_name || ' ' || object_type FROM user_objects WHERE edition_name IS NOT NULL");
	}
}
