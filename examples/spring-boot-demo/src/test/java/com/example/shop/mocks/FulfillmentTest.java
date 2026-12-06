package com.example.shop.mocks;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.anyInt;
import static io.github.rponte.penitent.mock.PlsqlMocks.anyLong;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.doThrow;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.eqIgnoringFields;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.mock.PlsqlMocks;
import io.github.rponte.penitent.mock.spring.EnablePlsqlMocks;

/**
 * Example 16, mocks: {@code FULFILLMENT_PKG.FULFILL} runs for real, and the routines it calls are stubbed around it:
 * {@code CHECK_STOCK}, of the same package, and {@code PAYMENT_GATEWAY_PKG.CHARGE}, of another, which stands for a
 * system the tests cannot reach. A stub is PL/SQL, compiled in an edition of the test's own, so {@code FULFILL}
 * reaches it as it reaches the real routine; everything not stubbed stays real. Each test creates what it needs, and
 * its transaction is rolled back at its end.
 */
@DemoTest
@EnablePlsqlMocks
@Transactional
@DisplayName("Mocks: a routine running for real, the routines it calls, of its package and another, stubbed")
class FulfillmentTest {

	@Autowired Fulfillment fulfillment;
	@Autowired JdbcTemplate jdbc;

	/** Records the calls for {@code when} and {@code verify}; the database answers, with the stubs. */
	PaymentGateway gateway;

	long order;

	/**
	 * The test's {@code PlsqlMocks} comes as a parameter, here and in a test, with {@code @Autowired}, as Spring asks of
	 * every parameter it fills; a field of the class would do the same.
	 */
	@BeforeEach
	void an_order_of_two_mice_and_three_cables(@Autowired PlsqlMocks mocks) {
		gateway = mocks.mock(PaymentGateway.class);

		jdbc.update("INSERT INTO customers (name) VALUES ('Dora Mocks')");
		long customer = jdbc.queryForObject("SELECT id FROM customers WHERE name = 'Dora Mocks'", Long.class);
		long mouse = productWith("MOUSE-161", "49.90", 10);
		long cable = productWith("CABLE-161", "15.00", 10);
		jdbc.update("INSERT INTO orders (customer_id) VALUES (?)", customer);
		order = jdbc.queryForObject("SELECT MAX(id) FROM orders WHERE customer_id = ?", Long.class, customer);
		jdbc.update("INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, ?, 2, 49.90)",
				order, mouse);
		jdbc.update("INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, ?, 3, 15.00)",
				order, cable);
	}

	@Test
	@DisplayName("without a stub, the real gateway runs, and fails: why the other tests stub it")
	void without_a_stub() {
		// act, assert
		assertThatThrownBy(() -> fulfillment.fulfill(order))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20399));
	}

	@Test
	@DisplayName("another package's procedure stubbed, its OUT set by the stub: FULFILL writes the code it got")
	void an_out_set_by_the_stub() {
		// arrange
		doNothing().when(gateway).charge(any(), out("AUTH-7731"));

		// act
		String status = fulfillment.fulfill(order);

		// assert
		assertThat(status).isEqualTo("PAID");
		assertThat(jdbc.queryForMap("SELECT amount, auth_code FROM fulfillments WHERE order_id = ?", order))
				.containsEntry("AUTH_CODE", "AUTH-7731")
				.hasEntrySatisfying("AMOUNT", amount -> assertThat((BigDecimal) amount).isEqualByComparingTo("144.80"));
		// what FULFILL computed and sent, recorded by the stub: the record by value, but for the moment it was asked
		verify(gateway).charge(eqIgnoringFields(PaymentRequest.of(order, "144.80"), "requestedAt"), any());
	}

	@Test
	@DisplayName("a routine of the same package stubbed: FULFILL stops at the item, and never charges")
	void a_routine_of_the_same_package(@Autowired PlsqlMocks mocks) {
		// arrange: a mock made of the application's own bean, its interface found behind the bean's proxy; in stock as
		// far as the table goes, short as far as the stub goes
		Fulfillment stock = mocks.mock(fulfillment);
		when(stock.checkStock(anyLong(), anyInt())).thenReturn(true);
		when(stock.checkStock(anyLong(), eq(3))).thenReturn(false);
		doNothing().when(gateway).charge(any(), out("AUTH-UNUSED"));

		// act
		String status = fulfillment.fulfill(order);

		// assert
		assertThat(status).isEqualTo("BACKORDERED");
		verify(gateway, never()).charge(any(), any());
	}

	@Test
	@DisplayName("an error the stub raises, which FULFILL catches: the card declined, and nothing written")
	void an_error_the_routine_handles() {
		// arrange
		doThrow(-20300, "card declined").when(gateway).charge(any(), any());

		// act
		String status = fulfillment.fulfill(order);

		// assert
		assertThat(status).isEqualTo("PAYMENT_DECLINED");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fulfillments WHERE order_id = ?", Integer.class, order))
				.isZero();
	}

	@Test
	@DisplayName("an error the stub raises, which FULFILL lets through: it reaches Java as the routine's error")
	void an_error_that_reaches_java() {
		// arrange
		doThrow(-20301, "the gateway did not answer in time").when(gateway).charge(any(), any());

		// act, assert
		assertThatThrownBy(() -> fulfillment.fulfill(order))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> {
					assertThat(e.getCode()).isEqualTo(20301);
					assertThat(e.getReason()).isEqualTo("the gateway did not answer in time");
				});
	}

	@Test
	@DisplayName("a stub matched by value: the card declined for this order's request only, any other one approved")
	void a_stub_that_matches_by_value() {
		// arrange: the last stub that matches wins
		doNothing().when(gateway).charge(any(), out("AUTH-5150"));
		doThrow(-20300, "card declined").when(gateway)
				.charge(eqIgnoringFields(PaymentRequest.of(order, "144.80"), "requestedAt"), any());

		// act
		String status = fulfillment.fulfill(order);

		// assert
		assertThat(status).isEqualTo("PAYMENT_DECLINED");
	}

	@Test
	@DisplayName("a call no stub matches fails, listing the arguments it got and the stubs it was compared with")
	void a_call_no_stub_matches() {
		// arrange: a stub for another amount only
		doNothing().when(gateway).charge(eqIgnoringFields(PaymentRequest.of(order, "99.90"), "requestedAt"),
				out("AUTH-0000"));

		// act, assert
		assertThatThrownBy(() -> fulfillment.fulfill(order))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> {
					assertThat(e.getCode()).isEqualTo(20999);
					assertThat(e.getReason())
							.startsWith("SHOP.PAYMENT_GATEWAY_PKG.CHARGE: no stub matches the arguments [{\"ORDER_ID\":" + order
									+ ",\"AMOUNT\":144.8,\"CURRENCY\":\"BRL\",\"REQUESTED_AT\":")
							.endsWith("the stubs, the last first: [eqIgnoringFields({\"ORDER_ID\":" + order
									+ ",\"AMOUNT\":99.9,\"CURRENCY\":\"BRL\"}, \"requestedAt\")]");
				});
	}

	/** A product at a price, with a stock, its name its SKU; its id. */
	private long productWith(String sku, String price, int stock) {
		jdbc.update("INSERT INTO products (sku, name, price, stock) VALUES (?, ?, ?, ?)", sku, sku, new BigDecimal(price),
				stock);
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}
}
