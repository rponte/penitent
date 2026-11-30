package com.example.shop.scalars;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 1, scalars: {@link Products} calls {@code PRODUCTS_PKG} with numbers, texts, dates, timestamps and booleans.
 * Each test creates the products it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Scalars: numbers, texts, dates and booleans, in and out")
class ProductsTest {

	@Autowired Products products;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	@Test
	@DisplayName("a procedure returns the generated id through an OUT parameter")
	void adds_a_product_and_reads_its_id_from_an_out() {
		// arrange
		PlsqlOut<Long> id = new PlsqlOut<>();

		// act
		products.addProduct("KB-001", "Mechanical keyboard", new BigDecimal("349.90"), LocalDate.of(2026, 3, 2), id);

		// assert
		assertThat(id.get()).isPositive();
		assertThat(jdbc.queryForObject("SELECT name FROM products WHERE id = ? AND sku = 'KB-001'", String.class,
				id.get())).isEqualTo("Mechanical keyboard");
		assertThat(jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, id.get()))
				.isEqualByComparingTo("349.90");
		assertThat(jdbc.queryForObject("SELECT launched_on FROM products WHERE id = ?", LocalDate.class, id.get()))
				.isEqualTo(LocalDate.of(2026, 3, 2));
	}

	@Test
	@DisplayName("functions return a VARCHAR2 as a String and a NUMBER as a BigDecimal")
	void reads_a_text_and_a_number() {
		// arrange
		long id = productWith("MS-001", "Wireless mouse", "129.90", null);

		// act
		String name = products.nameOf(id);
		BigDecimal price = products.priceOf(id);

		// assert
		assertThat(name).isEqualTo("Wireless mouse");
		assertThat(price).isEqualByComparingTo("129.90");
	}

	@Test
	@DisplayName("a DATE is a LocalDate, both ways")
	void sends_and_reads_a_date() {
		// arrange
		long id = productWith("MN-001", "27-inch monitor", "1899.00", LocalDate.of(2026, 11, 20));

		// act
		Optional<LocalDate> launchedOn = products.launchedOn(id);
		Optional<Integer> days = products.daysSinceLaunch(id, LocalDate.of(2026, 11, 30));

		// assert
		assertThat(launchedOn).contains(LocalDate.of(2026, 11, 20));
		assertThat(days).contains(10);
	}

	@Test
	@DisplayName("a TIMESTAMP is a LocalDateTime, both ways, with its fraction of a second")
	void sends_and_reads_a_timestamp() {
		// arrange
		long id = productWith("HS-001", "Headset", "499.00", null);
		LocalDateTime at = LocalDateTime.of(2026, 11, 30, 14, 30, 15, 123_456_000);

		// act
		products.reprice(id, new BigDecimal("449.00"), at);
		LocalDateTime repricedAt = products.repricedAt(id);

		// assert
		assertThat(repricedAt).isEqualTo(at);
		assertThat(products.priceOf(id)).isEqualByComparingTo("449.00");
	}

	@Test
	@DisplayName("an IN OUT NUMBER sends a value and reads the one the procedure gives back")
	void adds_to_the_stock_through_an_in_out() {
		// arrange
		long id = productWith("CB-001", "USB-C cable", "39.90", null);
		PlsqlOut<Integer> quantity = PlsqlOut.of(5);

		// act
		products.restock(id, quantity);

		// assert
		assertThat(quantity.get()).isEqualTo(5);
		assertThat(jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, id)).isEqualTo(5);
	}

	@Test
	@DisplayName("a native BOOLEAN is a boolean, both ways, without an annotation")
	void sends_and_reads_a_native_boolean() {
		// arrange
		long id = productWith("WC-001", "Webcam", "259.00", null);

		// act
		products.setFeatured(id, true);
		boolean featured = products.isFeatured(id);

		// assert
		assertThat(featured).isTrue();
		assertThat(jdbc.queryForObject("SELECT featured FROM products WHERE id = ?", Boolean.class, id)).isTrue();
	}

	@Test
	@DisplayName("a flag stored as 'S' or 'N' is a boolean, both ways, with @PlsqlBoolean")
	void sends_and_reads_a_flag_with_plsql_boolean() {
		// arrange
		long id = productWith("SP-001", "Speakers", "319.00", null);

		// act
		products.setActive(id, false);
		boolean active = products.activeFlag(id);

		// assert
		assertThat(active).isFalse();
		assertThat(jdbc.queryForObject("SELECT active FROM products WHERE id = ?", String.class, id)).isEqualTo("N");
	}

	@Test
	@DisplayName("a NULL returned is an empty Optional")
	void reads_null_as_an_empty_optional() {
		// arrange
		long id = productWith("TB-001", "Tablet", "2499.00", null);

		// act
		Optional<LocalDate> launchedOn = products.launchedOn(id);
		Optional<Integer> days = products.daysSinceLaunch(id, LocalDate.of(2026, 11, 30));

		// assert
		assertThat(launchedOn).isEmpty();
		assertThat(days).isEmpty();
	}

	@Test
	@DisplayName("a NULL read into a primitive is refused, never a made-up 0")
	void refuses_null_into_a_primitive() {
		// arrange
		long id = productWith("TB-002", "Tablet stand", "89.00", null);
		ProductsAsPrimitives primitives = SpringPlsqlPackages.create(ProductsAsPrimitives.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> primitives.daysSinceLaunch(id, LocalDate.of(2026, 11, 30)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("DAYS_SINCE_LAUNCH");
	}

	@Test
	@DisplayName("a null sent is stored as NULL")
	void stores_a_null_sent() {
		// arrange
		PlsqlOut<Long> id = new PlsqlOut<>();

		// act
		products.addProduct("PR-001", "Printer", new BigDecimal("899.00"), null, id);

		// assert
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id = ? AND launched_on IS NULL",
				Integer.class, id.get())).isEqualTo(1);
	}

	@Test
	@DisplayName("an IN OUT sent as null goes as NULL, and reads the value the procedure gives back")
	void sends_null_through_an_in_out() {
		// arrange
		long id = productWith("CB-002", "HDMI cable", "29.90", null);
		jdbc.update("UPDATE products SET stock = 7 WHERE id = ?", id);
		PlsqlOut<Integer> quantity = PlsqlOut.of(null);

		// act
		products.restock(id, quantity);

		// assert
		assertThat(quantity.get()).isEqualTo(7);
	}

	@Test
	@DisplayName("a flag read without @PlsqlBoolean is refused, instead of turning 'S' into false")
	void refuses_a_flag_read_without_plsql_boolean() {
		// arrange
		long id = productWith("SP-002", "Soundbar", "999.00", null);
		ProductsWithoutFlagLiterals withoutLiterals = SpringPlsqlPackages.create(ProductsWithoutFlagLiterals.class,
				dataSource);

		// act, assert
		assertThatThrownBy(() -> withoutLiterals.activeFlag(id))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cannot convert 'S' to boolean: expected 'Y' or 'N'");
	}

	/** A product as {@code products} has it, active, with no stock; its id. */
	private long productWith(String sku, String name, String price, LocalDate launchedOn) {
		jdbc.update("INSERT INTO products (sku, name, price, launched_on) VALUES (?, ?, ?, ?)", sku, name,
				new BigDecimal(price), launchedOn);
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}

	/**
	 * The same package, declared wrong on purpose: a NUMBER that may be NULL read into an {@code int}. Nested, so that
	 * the starter does not register it, nor validate it at startup.
	 */
	@PlsqlPackage("PRODUCTS_PKG")
	interface ProductsAsPrimitives {

		int daysSinceLaunch(long id, LocalDate today);
	}

	/** The same package, with the flag read as a boolean but without its literals. */
	@PlsqlPackage("PRODUCTS_PKG")
	interface ProductsWithoutFlagLiterals {

		boolean activeFlag(long id);
	}
}
