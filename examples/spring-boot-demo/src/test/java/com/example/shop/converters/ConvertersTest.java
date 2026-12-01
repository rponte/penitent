package com.example.shop.converters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;
import com.example.shop.converters.ConvertersConfiguration.Catalog;
import com.example.shop.converters.ConvertersConfiguration.PaymentReports;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 4, converters: {@link Payments} calls {@code PAYMENTS_PKG}, a package of {@code NUMBER}s and
 * {@code VARCHAR2}s, with the domain's types: a value object, enums by name and by code, and a {@code UUID}; with
 * converters for the whole application, for one interface, and replacing one of the first for one interface. Each test
 * creates the orders and payments it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Converters: the domain's types, for the application, for one interface, and on one method")
class ConvertersTest {

	@Autowired Payments payments;
	@Autowired PaymentReports reports;
	@Autowired Catalog catalog;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;
	@Autowired ApplicationContext context;

	@Test
	@DisplayName("a value object, an enum by its name and a UUID are sent to plain Oracle types")
	void sends_the_domains_types() {
		// arrange
		long order = orderOf("Ana Lima");
		UUID transaction = UUID.randomUUID();

		// act
		long id = payments.pay(order, PaymentMethod.PIX, new Money(new BigDecimal("99.90")), transaction);

		// assert
		assertThat(jdbc.queryForMap("SELECT method, amount, transaction_id, status FROM payments WHERE id = ?", id))
				.containsExactlyInAnyOrderEntriesOf(Map.of("METHOD", "PIX", "AMOUNT", new BigDecimal("99.9"),
						"TRANSACTION_ID", transaction.toString(), "STATUS", "P"));
	}

	@Test
	@DisplayName("an enum by its code, with @PlsqlConvert on the method: 'A' is read as APPROVED")
	void reads_an_enum_by_its_code() {
		// arrange
		UUID transaction = paymentOf("Bruno Costa", "10.00", "A");

		// act
		PaymentStatus status = payments.statusOf(transaction);

		// assert
		assertThat(status).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	@DisplayName("the same converter on a parameter: REFUSED is sent as 'R'")
	void sends_an_enum_by_its_code() {
		// arrange
		UUID transaction = paymentOf("Carla Dias", "10.00", "P");

		// act
		payments.setStatus(transaction, PaymentStatus.REFUSED);

		// assert
		assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE transaction_id = ?", String.class,
				transaction.toString())).isEqualTo("R");
	}

	@Test
	@DisplayName("a %ROWTYPE into a record, each column through its conversion")
	void reads_a_row_through_the_converters() {
		// arrange
		UUID transaction = paymentOf("Diego Melo", "250.00", "A");

		// act
		Payment payment = payments.findPayment(transaction);

		// assert
		assertThat(payment.method()).isEqualTo(PaymentMethod.CARD);
		assertThat(payment.status()).isEqualTo(PaymentStatus.APPROVED);
		assertThat(payment.amount()).isEqualTo(new Money(new BigDecimal("250"))); // NUMBER(10, 2) reads 250, not 250.00
		assertThat(payment.transactionId()).isEqualTo(transaction);
	}

	@Test
	@DisplayName("a value object read through the application's converter, and NULL kept as null by ofNullable")
	void reads_a_value_object_and_null() {
		// arrange
		long paid = orderOf("Elisa Rocha");
		insertPayment(paid, "30.00", "A");
		insertPayment(paid, "20.50", "A");
		long unpaid = orderOf("Fábio Nunes");

		// act
		Money total = payments.totalPaid(paid);
		Money nothing = payments.totalPaid(unpaid);

		// assert
		assertThat(total).isEqualTo(new Money(new BigDecimal("50.5")));
		assertThat(nothing).isNull();
	}

	@Test
	@DisplayName("an interface with a converter of its own, created by hand: the enum by its code on every method")
	void an_interface_with_converters_of_its_own() {
		// arrange
		paymentOf("Helena Reis", "10.00", "P");
		UUID approved = paymentOf("Igor Souza", "10.00", "A");

		// act
		int pending = reports.countByStatus(PaymentStatus.PENDING);
		PaymentStatus status = reports.statusOf(approved);

		// assert
		assertThat(pending).isEqualTo(1);
		assertThat(status).isEqualTo(PaymentStatus.APPROVED);
		// nested, so the starter's scan left it out: one bean, the one created by hand
		assertThat(context.getBeansOfType(PaymentReports.class)).hasSize(1);
		// outside the validation at startup, which covers what the starter registers: validated here
		PlsqlPackages.validate(reports);
	}

	@Test
	@DisplayName("with replaces the application's converter for one interface: the SKU normalized before it is sent")
	void with_replaces_a_converter_for_one_interface() {
		// arrange
		productWith("KB-01", "129.00");
		Sku typed = new Sku(" kb-01 ");

		// act
		Money asTyped = payments.priceOf(typed);
		Money normalized = catalog.priceOf(typed);

		// assert
		assertThat(asTyped).isNull();
		assertThat(normalized).isEqualTo(new Money(new BigDecimal("129")));
		PlsqlPackages.validate(catalog);
	}

	@Test
	@DisplayName("without a converter, a type Penitent does not carry is refused by validate, before any call")
	void a_type_without_a_converter_is_refused() {
		// arrange: the same package, created without the application's settings, so without their converters
		PricesWithoutConverters prices = SpringPlsqlPackages.create(PricesWithoutConverters.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(prices))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("priceOf(Sku): P_SKU of SHOP.PAYMENTS_PKG.PRICE_OF is a VARCHAR2, and Sku is not a"
						+ " type Penitent carries: declare a converter, as PlsqlConverter<Sku, String>, with"
						+ " @PlsqlConvert or in a registry");
	}

	/** A customer and an order of it; the order's id. */
	private long orderOf(String customer) {
		jdbc.update("INSERT INTO customers (name) VALUES (?)", customer);
		long customerId = jdbc.queryForObject("SELECT id FROM customers WHERE name = ?", Long.class, customer);
		jdbc.update("INSERT INTO orders (customer_id) VALUES (?)", customerId);
		return jdbc.queryForObject("SELECT MAX(id) FROM orders WHERE customer_id = ?", Long.class, customerId);
	}

	/** An order of {@code customer}, and a payment of it by card, with {@code status}; the payment's transaction. */
	private UUID paymentOf(String customer, String amount, String status) {
		return insertPayment(orderOf(customer), amount, status);
	}

	private UUID insertPayment(long order, String amount, String status) {
		UUID transaction = UUID.randomUUID();
		jdbc.update("INSERT INTO payments (order_id, method, status, amount, transaction_id) VALUES (?, 'CARD', ?, ?, ?)",
				order, status, new BigDecimal(amount), transaction.toString());
		return transaction;
	}

	private void productWith(String sku, String price) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, ?)", sku, sku, new BigDecimal(price));
	}

	/** {@code PAYMENTS_PKG}, declared with {@link Sku}, created without converters. Nested: the starter skips it. */
	@PlsqlPackage("PAYMENTS_PKG")
	interface PricesWithoutConverters {

		Money priceOf(Sku sku);
	}
}
