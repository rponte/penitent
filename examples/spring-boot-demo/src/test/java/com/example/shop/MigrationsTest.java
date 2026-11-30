package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.composites.Address;
import com.example.shop.composites.Customers;

/**
 * The schema the migrations leave: nothing INVALID, which Penitent would refuse to call, as {@code afterMigrate.sql}
 * compiles whatever a migration left so.
 */
@DemoTest
@DisplayName("The migrations leave nothing invalid")
class MigrationsTest {

	@Autowired Flyway flyway;
	@Autowired JdbcTemplate jdbc;
	@Autowired Customers customers;

	@Test
	@DisplayName("after the application starts, SHOP has no INVALID object")
	void leaves_no_invalid_object() {
		// act
		int invalid = invalidObjects();

		// assert
		assertThat(invalid).isZero();
	}

	@Test
	@DisplayName("a package left INVALID is compiled by afterMigrate.sql, and Penitent calls it again")
	void compiles_a_package_left_invalid() {
		// arrange
		jdbc.execute("DECLARE l_id NUMBER; BEGIN"
				+ " SELECT object_id INTO l_id FROM user_objects WHERE object_name = 'CUSTOMERS_PKG'"
				+ " AND object_type = 'PACKAGE';"
				+ " DBMS_UTILITY.INVALIDATE(l_id); END;");
		assertThat(invalidObjects()).as("objects invalid before the migrate").isPositive();

		// act
		flyway.migrate();

		// assert
		assertThat(invalidObjects()).isZero();
		assertThat(customers.normalize(new Address(" rua do sol, 5 ", "natal", "59000-000")))
				.isEqualTo(new Address("Rua Do Sol, 5", "NATAL", "59000000"));
	}

	private int invalidObjects() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM user_objects WHERE status = 'INVALID'", Integer.class);
	}
}
