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
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * {@link PlsqlMocks#prepare} on a schema whose objects depend on its packages without editions covering them (#247).
 * Oracle refuses a noneditioned object that depends on an editioned one, so {@code ENABLE EDITIONS FOR PACKAGE} fails
 * with {@code ORA-38819} while one does; {@code FORCE} would leave it {@code INVALID} for good, as a recompilation
 * cannot resolve an editioned object from a noneditioned one. A private synonym of the schema can be editioned too,
 * so {@code prepare} enables editions for synonyms too, when they are what stands in the way; anything else it
 * refuses, before changing the schema, naming each object and what to do.
 *
 * <p>Each test has a schema of its own, as {@code ENABLE EDITIONS} cannot be undone. From Oracle 12.1 on: Oracle 11.2,
 * legacy, has a script of its own, in {@link PrepareEditions11gTest}.
 */
class PrepareEditionsTest {

	private static final AtomicInteger SCHEMAS = new AtomicInteger();

	/** The pools of the schemas a test created, closed after it, so that their sessions do not pile up (#418). */
	private static final List<HikariDataSource> POOLS = new ArrayList<>();

	@BeforeAll
	static void fromOracle12c() {
		Assumptions.assumeTrue(TestDatabase.oracle().majorVersion() >= 12, "Oracle 11.2 has a script of its own");
	}

	@AfterEach
	void closePools() {
		closeSchemaPools();
	}

	static void closeSchemaPools() {
		POOLS.forEach(HikariDataSource::close);
		POOLS.clear();
	}

	@Test
	@DisplayName("penitent-mock-admin-11g.sql, Oracle 11.2's, refused on a later version before any change, naming the"
			+ " script to apply")
	void the_11g_script_refused() {
		Schema schema = Schema.create();
		schema.execute("CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		assertThatThrownBy(() -> io.github.rponte.penitent.mock.internal.Scripts.apply(
				io.github.rponte.penitent.mock.internal.Scripts.ADMIN_11G, TestDatabase.adminPool(), schema.name))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin-11g.sql is for Oracle 11.2 only")
				.hasMessageContaining("apply penitent-mock-admin.sql instead")
				.hasMessageContaining("Nothing was changed");
		assertThat(schema.editionedTypes()).isEmpty();
		assertThat(schema.list("SELECT privilege FROM user_sys_privs WHERE privilege LIKE '% EDITION'")).isEmpty();
	}

	@PlsqlPackage("RATES_PKG")
	interface RatesPkg {
		BigDecimal rate();
	}

	/** The same package, through its synonym. */
	@PlsqlPackage("RATES")
	interface Rates {
		BigDecimal rate();
	}

	@Test
	@DisplayName("a private synonym for one of the schema's packages: editions for synonyms first, and every object"
			+ " still valid and answering")
	void a_private_synonym_for_a_package() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;",
				"CREATE SYNONYM rates FOR rates_pkg",
				"CREATE PACKAGE quotes AS FUNCTION total RETURN NUMBER; END quotes;",
				"CREATE PACKAGE BODY quotes AS FUNCTION total RETURN NUMBER IS BEGIN RETURN rates.rate * 10; END;"
						+ " END quotes;");

		// act
		schema.prepare();

		// assert
		assertThat(schema.editionedTypes()).contains("SYNONYM", "PACKAGE", "PACKAGE BODY", "VIEW", "FUNCTION",
				"PROCEDURE");
		assertThat(schema.invalidObjects()).isEmpty();
		assertThat(PlsqlPackages.create(Rates.class, schema.pool).rate()).isEqualByComparingTo("1");

		DataSource wrapped = PlsqlMocks.wrap(schema.pool);
		try (PlsqlMocks mocks = PlsqlMocks.on(wrapped)) {
			mocks.begin();
			when(mocks.mock(RatesPkg.class).rate()).thenReturn(new BigDecimal("2"));
			assertThat(PlsqlPackages.create(Rates.class, wrapped).rate()).isEqualByComparingTo("2");
		}
	}

	@Test
	@DisplayName("a private synonym for a standalone function: editions for synonyms too, and the function answering")
	void a_private_synonym_for_a_function() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE FUNCTION tax_rate RETURN NUMBER IS BEGIN RETURN 0.1; END tax_rate;",
				"CREATE SYNONYM tax FOR tax_rate");

		// act
		schema.prepare();

		// assert
		assertThat(schema.editionedTypes()).contains("SYNONYM", "FUNCTION");
		assertThat(schema.invalidObjects()).isEmpty();
		assertThat(schema.list("SELECT TO_CHAR(tax) FROM dual")).containsExactly(".1");
	}

	@Test
	@DisplayName("prepare applied again on a prepared schema, as on a shared database: nothing changes")
	void applied_again() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE SYNONYM rates FOR rates_pkg");
		schema.prepare();

		// act
		schema.prepare();

		// assert
		assertThat(schema.editionedTypes()).contains("SYNONYM", "PACKAGE");
		assertThat(schema.invalidObjects()).isEmpty();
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
				"GRANT EXECUTE ON rates_pkg TO " + other.name);
		other.execute(
				"CREATE PACKAGE quotes AS FUNCTION total RETURN NUMBER; END quotes;",
				"CREATE PACKAGE BODY quotes AS FUNCTION total RETURN NUMBER IS BEGIN RETURN " + schema.name
						+ ".rates_pkg.rate * 10; END; END quotes;");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin.sql: cannot enable editions for PACKAGE in " + schema.name)
				.hasMessageContaining(other.name + ".QUOTES, a package body of another schema that depends on "
						+ schema.name + ".RATES_PKG: enable editions for " + other.name + " first, for its package"
						+ " bodies, or make it not depend on " + schema.name + ".RATES_PKG");
		assertThat(schema.editionedTypes()).isEmpty();
		assertThat(other.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("a type that uses a synonym, and no synonym for a package: editions for synonyms are left alone")
	void a_type_that_uses_a_synonym() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE TYPE money_t AS OBJECT (v NUMBER)",
				"CREATE SYNONYM money_syn FOR money_t",
				"CREATE TYPE price_t AS OBJECT (value money_syn)",
				"CREATE TABLE prices (p price_t)",
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;");

		// act
		schema.prepare();

		// assert
		assertThat(schema.editionedTypes()).contains("PACKAGE").doesNotContain("SYNONYM");
		assertThat(schema.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("a public synonym for one of the schema's packages: refused before any change, saying what to do")
	void a_public_synonym() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;");
		String publicSynonym = schema.name + "_RATES";
		TestDatabase.oracle().executeAsAdmin("CREATE PUBLIC SYNONYM " + publicSynonym + " FOR " + schema.name
				+ ".rates_pkg");
		try {
			// act, assert
			assertThatThrownBy(schema::prepare)
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith("penitent-mock-admin.sql: cannot enable editions for PACKAGE in " + schema.name)
					.hasMessageContaining("ORA-38819")
					.hasMessageContaining("PUBLIC." + publicSynonym + ", a public synonym for " + schema.name
							+ ".RATES_PKG: a public synonym is never editioned; drop it, or replace it with private"
							+ " synonyms in the schemas that use it")
					.hasMessageContaining("FORCE");
			assertThat(schema.editionedTypes()).isEmpty();
			assertThat(schema.invalidObjects()).isEmpty();
		} finally {
			TestDatabase.oracle().executeAsAdmin("DROP PUBLIC SYNONYM " + publicSynonym);
		}
	}

	@Test
	@DisplayName("the body of an object type that calls one of the schema's packages: refused, naming it")
	void a_type_body_that_calls_a_package() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;",
				"CREATE TYPE price_t AS OBJECT (v NUMBER, MEMBER FUNCTION taxed RETURN NUMBER)",
				"CREATE TYPE BODY price_t AS MEMBER FUNCTION taxed RETURN NUMBER IS BEGIN RETURN v * rates_pkg.rate;"
						+ " END; END;");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin.sql: cannot enable editions for PACKAGE in " + schema.name)
				.hasMessageContaining(schema.name + ".PRICE_T, a type body that depends on " + schema.name
						+ ".RATES_PKG: editions do not cover a type body in " + schema.name
						+ "; make it not depend on " + schema.name + ".RATES_PKG");
		assertThat(schema.editionedTypes()).isEmpty();
		assertThat(schema.invalidObjects()).isEmpty();
	}

	@Test
	@DisplayName("a synonym for a package, and a type that uses a synonym: neither can be editioned, refused naming"
			+ " the type")
	void a_synonym_for_a_package_and_a_type_that_uses_one() {
		// arrange
		Schema schema = Schema.create();
		schema.execute(
				"CREATE PACKAGE rates_pkg AS FUNCTION rate RETURN NUMBER; END rates_pkg;",
				"CREATE PACKAGE BODY rates_pkg AS FUNCTION rate RETURN NUMBER IS BEGIN RETURN 1; END; END rates_pkg;",
				"CREATE SYNONYM rates FOR rates_pkg",
				"CREATE TYPE money_t AS OBJECT (v NUMBER)",
				"CREATE SYNONYM money_syn FOR money_t",
				"CREATE TYPE price_t AS OBJECT (value money_syn)");

		// act, assert
		assertThatThrownBy(schema::prepare)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("penitent-mock-admin.sql: cannot enable editions for SYNONYM in " + schema.name)
				.hasMessageContaining(schema.name + ".PRICE_T, a type that depends on " + schema.name
						+ ".MONEY_SYN: editions do not cover a type in " + schema.name + "; make it not depend on "
						+ schema.name + ".MONEY_SYN");
		assertThat(schema.editionedTypes()).doesNotContain("SYNONYM", "PACKAGE");
		assertThat(schema.invalidObjects()).isEmpty();
	}

	/** A schema of the test's own, created by the administrator, with its pool. */
	record Schema(String name, HikariDataSource pool) {

		static Schema create() {
			TestDatabase.pool();
			// within the 30 bytes of a name on Oracle 11.2 (#454)
			String name = "PENITENT_IT_MOCKS_P" + SCHEMAS.incrementAndGet() + "_" + System.nanoTime() % 100_000;
			OracleUnderTest oracle = TestDatabase.oracle();
			oracle.executeAsAdmin(
					"CREATE USER " + name + " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" QUOTA UNLIMITED ON "
							+ oracle.defaultTablespace(),
					"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE SYNONYM TO " + name);
			HikariDataSource pool = TestDatabase.newPool(name);
			POOLS.add(pool);
			return new Schema(name, pool);
		}

		void execute(String... statements) {
			TestDatabase.execute(pool, statements);
		}

		void prepare() {
			PlsqlMocks.prepare(TestDatabase.adminPool(), pool, name);
		}

		List<String> editionedTypes() {
			return list("SELECT object_type FROM user_editioned_types");
		}

		List<String> invalidObjects() {
			return list("SELECT object_name || ' ' || object_type FROM user_objects WHERE status = 'INVALID'");
		}

		List<String> list(String sql) {
			List<String> values = new ArrayList<>();
			try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
					ResultSet rows = statement.executeQuery(sql)) {
				while (rows.next()) {
					values.add(rows.getString(1));
				}
			} catch (SQLException e) {
				throw new IllegalStateException(e);
			}
			return values;
		}
	}
}
