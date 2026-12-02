package com.example.shop.standalone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 6, stand-alone routines: {@link Pricing} calls functions and a procedure that live directly in the schema,
 * with {@code @PlsqlSchema}. Each test creates what it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Stand-alone routines: functions and a procedure outside any package, with @PlsqlSchema")
class PricingTest {

	@Autowired Pricing pricing;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	@Test
	@DisplayName("a stand-alone function reads the schema's tables, as one of a package does")
	void a_function() {
		// arrange
		jdbc.update("INSERT INTO customers (name) VALUES ('Ana Lima')");
		long customer = jdbc.queryForObject("SELECT id FROM customers WHERE name = 'Ana Lima'", Long.class);
		long mouse = productWith("MOUSE-61", "49.90");
		long cable = productWith("CABLE-61", "15.00");
		jdbc.update("INSERT INTO orders (customer_id) VALUES (?)", customer);
		long order = jdbc.queryForObject("SELECT MAX(id) FROM orders WHERE customer_id = ?", Long.class, customer);
		jdbc.update("INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, ?, 2, 49.90)", order,
				mouse);
		jdbc.update("INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, ?, 3, 15.00)", order,
				cable);

		// act
		BigDecimal total = pricing.orderTotal(order);

		// assert
		assertThat(total).isEqualByComparingTo("144.80");
	}

	@Test
	@DisplayName("a parameter with a DEFAULT: left out by one method, given by another")
	void a_default() {
		// arrange
		BigDecimal price = new BigDecimal("100.00");

		// act
		BigDecimal withDefault = pricing.priceWithTax(price);
		BigDecimal withRate = pricing.priceWithTax(price, new BigDecimal("0.25"));

		// assert
		assertThat(withDefault).isEqualByComparingTo("110.00");
		assertThat(withRate).isEqualByComparingTo("125.00");
	}

	@Test
	@DisplayName("a stand-alone procedure writes, and its OUT tells how many rows it changed")
	void a_procedure() {
		// arrange
		long mouse = productWith("MOUSE-62", "50.00");
		int products = jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class);
		PlsqlOut<Integer> updated = new PlsqlOut<>();

		// act
		pricing.repriceAll(new BigDecimal("10"), updated);

		// assert
		assertThat(updated.get()).isEqualTo(products);
		assertThat(jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, mouse))
				.isEqualByComparingTo("55.00");
	}

	@Test
	@DisplayName("the schema named, as @PlsqlSchema(\"SHOP\"): the same routines")
	void a_named_schema() {
		// arrange
		InShop shop = SpringPlsqlPackages.create(InShop.class, dataSource);

		// act
		BigDecimal withDefault = shop.priceWithTax(new BigDecimal("20.00"));

		// assert
		assertThat(withDefault).isEqualByComparingTo("22.00");
	}

	@Test
	@DisplayName("@PlsqlPackage(\"\") is refused when the interface is created, pointing to @PlsqlSchema, rather than"
			+ " calling the schema's routines")
	void an_empty_package_name() {
		// act, assert
		assertThatThrownBy(() -> SpringPlsqlPackages.create(Erased.class, dataSource))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage(Erased.class.getName() + " declares @PlsqlPackage without a name; for the routines"
						+ " outside a package, use @PlsqlSchema");
	}

	/** A product at a price, its name its SKU; its id. */
	private long productWith(String sku, String price) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, ?)", sku, sku, new BigDecimal(price));
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}

	/** The schema by its name, as an application that calls another schema's routines would declare it. */
	@PlsqlSchema("SHOP")
	interface InShop {

		BigDecimal priceWithTax(BigDecimal price);
	}

	/** A package name erased by mistake. Nested, so that the starter does not register it, nor validate it at startup. */
	@PlsqlPackage("")
	interface Erased {

		BigDecimal priceWithTax(BigDecimal price);
	}
}
