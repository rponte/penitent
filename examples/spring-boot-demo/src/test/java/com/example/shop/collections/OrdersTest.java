package com.example.shop.collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Example 3, collections and cursors: {@link Orders} calls {@code ORDERS_PKG} with nested tables of an OBJECT, of
 * numbers and of texts, a {@code VARRAY}, a collection of a RECORD, {@code INDEX BY} tables, an OBJECT holding a
 * collection of collections, and cursors, returned and {@code OUT}. Each test creates the customers, products and
 * orders it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Collections and cursors: nested tables, a VARRAY, INDEX BY with its keys, and cursors")
class OrdersTest {

	@Autowired Orders orders;
	@Autowired JdbcTemplate jdbc;

	@Test
	@DisplayName("a collection of an OBJECT is sent as a list of records")
	void sends_a_collection_of_objects() {
		// arrange
		long customer = customerNamed("Ana Lima");
		long mouse = productWith("MOUSE-01", "49.90");
		long keyboard = productWith("KEYB-01", "129.00");

		// act
		long order = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 2), OrderItem.of(keyboard, 1)));

		// assert
		assertThat(jdbc.queryForList(
				"SELECT product_id, quantity, unit_price FROM order_items WHERE order_id = ? ORDER BY product_id", order))
				.containsExactly(
						Map.of("PRODUCT_ID", BigDecimal.valueOf(mouse), "QUANTITY", BigDecimal.valueOf(2),
								"UNIT_PRICE", new BigDecimal("49.9")),
						Map.of("PRODUCT_ID", BigDecimal.valueOf(keyboard), "QUANTITY", BigDecimal.ONE,
								"UNIT_PRICE", new BigDecimal("129")));
	}

	@Test
	@DisplayName("a collection of an OBJECT is read into a list of records, empty when there is none")
	void reads_a_collection_of_objects() {
		// arrange
		long customer = customerNamed("Bruno Costa");
		long mouse = productWith("MOUSE-02", "49.90");
		long order = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 3)));

		// act
		List<OrderItem> items = orders.itemsOf(order);

		// assert
		assertThat(items).containsExactly(new OrderItem(mouse, 3, new BigDecimal("49.9")));
		assertThat(orders.itemsOf(-1)).isEmpty();
	}

	@Test
	@DisplayName("a collection of numbers is sent from a list, an empty list as an empty collection")
	void sends_a_collection_of_numbers() {
		// arrange
		long customer = customerNamed("Carla Dias");
		long first = orderOf(customer);
		long second = orderOf(customer);
		long alreadyCancelled = orderOf(customer);
		jdbc.update("UPDATE orders SET status = 'CANCELLED' WHERE id = ?", alreadyCancelled);

		// act
		int cancelled = orders.cancelOrders(List.of(first, second, alreadyCancelled));

		// assert
		assertThat(cancelled).isEqualTo(2);
		assertThat(orders.cancelOrders(List.of())).isZero();
	}

	@Test
	@DisplayName("a NULL collection is an empty Optional, and an empty one an Optional of an empty list")
	void tells_a_null_collection_from_an_empty_one() {
		// arrange
		long customer = customerNamed("Diego Melo");
		long withCoupons = orderOf(customer);
		long withoutCoupons = orderOf(customer);
		jdbc.update("INSERT INTO order_coupons (order_id, code) VALUES (?, 'WELCOME10')", withCoupons);
		jdbc.update("INSERT INTO order_coupons (order_id, code) VALUES (?, 'FREESHIP')", withCoupons);

		// act
		Optional<List<String>> coupons = orders.couponsOf(withCoupons);
		Optional<List<String>> none = orders.couponsOf(withoutCoupons);
		Optional<List<String>> unknown = orders.couponsOf(-1);

		// assert
		assertThat(coupons).contains(List.of("FREESHIP", "WELCOME10"));
		assertThat(none).contains(List.of());
		assertThat(unknown).isEmpty();
	}

	@Test
	@DisplayName("a VARRAY is read into a list, as any collection")
	void reads_a_varray() {
		// arrange
		long customer = customerNamed("Elisa Rocha");
		long mouse = productWith("MOUSE-03", "49.90");
		long keyboard = productWith("KEYB-03", "129.00");
		long monitor = productWith("MON-03", "899.00");
		orders.placeOrder(customer, List.of(OrderItem.of(mouse, 5), OrderItem.of(keyboard, 2), OrderItem.of(monitor, 1)));
		orders.placeOrder(customer, List.of(OrderItem.of(keyboard, 4)));

		// act
		List<String> bestSellers = orders.bestSellers(2);

		// assert
		assertThat(bestSellers).containsExactly("KEYB-03", "MOUSE-03");
	}

	@Test
	@DisplayName("a collection of the package's RECORD is read into a list of records")
	void reads_a_collection_of_records() {
		// arrange
		long customer = customerNamed("Fábio Nunes");
		long mouse = productWith("MOUSE-04", "50.00");
		long keyboard = productWith("KEYB-04", "120.00");
		long first = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 2), OrderItem.of(keyboard, 1)));
		long empty = orders.placeOrder(customer, List.of());

		// act
		List<OrderSummary> summaries = orders.summariesOf(customer);

		// assert
		assertThat(summaries).containsExactly(
				new OrderSummary(first, 2, new BigDecimal("220")),
				new OrderSummary(empty, 0, BigDecimal.ZERO));
	}

	@Test
	@DisplayName("an INDEX BY table is read with its keys, the product ids, in their order")
	void reads_an_index_by_table() {
		// arrange
		long customer = customerNamed("Gabriela Lopes");
		long mouse = productWith("MOUSE-05", "49.90");
		long keyboard = productWith("KEYB-05", "129.00");
		long order = orders.placeOrder(customer, List.of(OrderItem.of(keyboard, 7), OrderItem.of(mouse, 3)));

		// act
		Map<Integer, Integer> quantities = orders.quantitiesOf(order);

		// assert: by product id, the mouse's first, as it was created first
		assertThat(quantities).containsExactly(Map.entry((int) mouse, 3), Map.entry((int) keyboard, 7));
	}

	@Test
	@DisplayName("an INDEX BY table is sent with its keys, sparse product ids reaching PL/SQL as they are")
	void sends_an_index_by_table() {
		// arrange: three products, of which the order takes the first and the last, so the keys have a gap
		long customer = customerNamed("Gustavo Prado");
		long mouse = productWith("MOUSE-11", "49.90");
		productWith("CABLE-11", "9.90");
		long keyboard = productWith("KEYB-11", "129.00");
		long order = orderOf(customer);

		// act
		int added = orders.addItems(order, Map.of((int) mouse, 2, (int) keyboard, 1));

		// assert
		assertThat(added).isEqualTo(2);
		assertThat(orders.quantitiesOf(order)).containsExactly(Map.entry((int) mouse, 2), Map.entry((int) keyboard, 1));
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 is read with its keys, the SKUs, in Oracle's order of them, and sent")
	void reads_and_sends_an_index_by_varchar2() {
		// arrange
		long customer = customerNamed("Heloisa Matos");
		productWith("MOUSE-12", "49.90");
		productWith("KEYB-12", "129.00");

		// act
		long order = orders.placeOrderBySku(customer, Map.of("MOUSE-12", 3, "KEYB-12", 1));
		Map<String, Integer> bySku = orders.quantitiesBySku(order);

		// assert: KEYB before MOUSE, the order PL/SQL keeps the keys in
		assertThat(bySku).containsExactly(Map.entry("KEYB-12", 1), Map.entry("MOUSE-12", 3));
	}

	@Test
	@DisplayName("a null key is refused before the call, naming the parameter: PL/SQL has no NULL key")
	void refuses_a_null_key() {
		// arrange
		long customer = customerNamed("Iara Pinto");
		Map<String, Integer> withANullKey = new HashMap<>();
		withANullKey.put(null, 1);
		int ordersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);

		// act, assert
		assertThatThrownBy(() -> orders.placeOrderBySku(customer, withANullKey))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("placeOrderBySku(long, Map): P_QUANTITIES of SHOP.ORDERS_PKG.PLACE_ORDER_BY_SKU: it is"
						+ " SHOP.ORDERS_PKG.QUANTITY_BY_SKU_T, INDEX BY VARCHAR2(20), and the Map has a null key, which it"
						+ " cannot hold: give each value a String key");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isEqualTo(ordersBefore);
	}

	@Test
	@DisplayName("an OBJECT with a collection of collections is read into a record with a List of Lists, and sent")
	void reads_and_sends_a_collection_of_collections() {
		// arrange
		long customer = customerNamed("Jonas Freitas");
		long cable = productWith("CABLE-13", "9.90");
		long keyboard = productWith("KEYB-13", "129.00");
		long mouse = productWith("MOUSE-13", "49.90");
		long order = orders.placeOrder(customer,
				List.of(OrderItem.of(cable, 1), OrderItem.of(keyboard, 1), OrderItem.of(mouse, 1)));

		// act
		ShipmentPlan plan = orders.shipmentPlanOf(order, 2);

		// assert: two to a box, by SKU
		assertThat(plan).isEqualTo(new ShipmentPlan(order, List.of(List.of("CABLE-13", "KEYB-13"), List.of("MOUSE-13"))));
		assertThat(orders.boxHolding(plan, "MOUSE-13")).isEqualTo(2);
		assertThat(orders.boxHolding(new ShipmentPlan(order, List.of(List.of(), List.of("KEYB-13"))), "KEYB-13"))
				.as("an empty box sent as an empty collection").isEqualTo(2);
	}

	@Test
	@DisplayName("a cursor returned is read whole into a list of records, a column into an enum by its name")
	void reads_a_cursor_into_records() {
		// arrange
		long customer = customerNamed("Helena Reis");
		long mouse = productWith("MOUSE-06", "50.00");
		long open = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 2)));
		long cancelled = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 1)));
		orders.cancelOrders(List.of(cancelled));

		// act
		List<OrderRow> rows = orders.ordersOf(customer);

		// assert
		assertThat(rows).containsExactly(
				new OrderRow(open, OrderStatus.OPEN, new BigDecimal("100")),
				new OrderRow(cancelled, OrderStatus.CANCELLED, new BigDecimal("50")));
		assertThat(orders.ordersOf(-1)).isEmpty();
	}

	@Test
	@DisplayName("a cursor with a column that is a cursor is read into records with a List, empty for no items")
	void reads_a_column_that_is_a_cursor_into_a_list() {
		// arrange
		long customer = customerNamed("Fabio Nunes");
		long mouse = productWith("MOUSE-121", "49.90");
		long keyboard = productWith("KEYBOARD-121", "129.90");
		long withItems = orders.placeOrder(customer, List.of(OrderItem.of(keyboard, 1), OrderItem.of(mouse, 2)));
		long withoutItems = orderOf(customer);

		// act
		List<OrderWithItems> rows = orders.ordersWithItems(customer);

		// assert
		assertThat(rows).extracting(OrderWithItems::id).containsExactly(withItems, withoutItems);
		assertThat(rows.get(0).status()).isEqualTo(OrderStatus.OPEN);
		assertThat(rows.get(0).items()).containsExactly(new OrderItem(mouse, 2, new BigDecimal("49.9")),
				new OrderItem(keyboard, 1, new BigDecimal("129.9")));
		assertThat(rows.get(1).items()).as("an order without items").isEmpty();
	}

	@Test
	@DisplayName("an OUT cursor is read into a PlsqlOut of a list of JavaBeans")
	void reads_an_out_cursor_into_beans() {
		// arrange
		long customer = customerNamed("Igor Souza");
		long open = orderOf(customer);
		long cancelled = orderOf(customer);
		orders.cancelOrders(List.of(cancelled));
		PlsqlOut<List<OrderBean>> rows = new PlsqlOut<>();

		// act
		orders.searchOrders(OrderStatus.CANCELLED, rows);

		// assert
		assertThat(rows.get()).extracting(OrderBean::getId, OrderBean::getCustomerId, OrderBean::getStatus)
				.contains(org.assertj.core.groups.Tuple.tuple(cancelled, customer, OrderStatus.CANCELLED))
				.doesNotContain(org.assertj.core.groups.Tuple.tuple(open, customer, OrderStatus.OPEN));
	}

	@Test
	@DisplayName("a cursor of a single column is read into a list of its values")
	void reads_a_single_column_cursor() {
		// arrange
		long customer = customerNamed("Júlia Freitas");
		long mouse = productWith("MOUSE-07", "49.90");
		long keyboard = productWith("KEYB-07", "129.00");
		long order = orders.placeOrder(customer, List.of(OrderItem.of(mouse, 1), OrderItem.of(keyboard, 1)));

		// act
		List<String> skus = orders.skusOf(order);

		// assert
		assertThat(skus).containsExactly("KEYB-07", "MOUSE-07");
	}

	/** A customer with only a name; its id. */
	private long customerNamed(String name) {
		jdbc.update("INSERT INTO customers (name) VALUES (?)", name);
		return jdbc.queryForObject("SELECT id FROM customers WHERE name = ?", Long.class, name);
	}

	/** A product at a price, its name its SKU; its id. */
	private long productWith(String sku, String price) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, ?)", sku, sku, new BigDecimal(price));
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}

	/** An open order without items; its id. */
	private long orderOf(long customer) {
		return orders.placeOrder(customer, List.of());
	}
}
