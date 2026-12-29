package com.example.shop.collections;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code ORDERS_PKG}, of {@code R__orders_pkg.sql}: collections, of the schema and of the package, as {@code List}s,
 * and cursors, read whole into lists during the call. Penitent reads each collection's element type from the
 * dictionary, so nothing here names an Oracle type.
 */
@PlsqlPackage("ORDERS_PKG")
public interface Orders {

	/** A nested table of an OBJECT, {@code ORDER_ITEM_LIST_T}, sent as a list of records. */
	long placeOrder(long customerId, List<OrderItem> items);

	/** The same collection, read; an empty list for an order without items, or none. */
	List<OrderItem> itemsOf(long orderId);

	/** A nested table of numbers, {@code ID_LIST_T}, sent; an empty list goes as an empty collection. */
	int cancelOrders(List<Long> orderIds);

	/**
	 * A collection the function returns NULL for an unknown order, and empty for an order without coupons: empty and
	 * {@code Optional.of(List.of())}, two different answers, as PL/SQL has them.
	 */
	Optional<List<String>> couponsOf(long orderId);

	/** A {@code VARRAY(5)}, {@code SKU_RANKING_T}, read as a list like any other collection. */
	List<String> bestSellers(int top);

	/** A collection of the package's RECORD, {@code ORDER_SUMMARY_LIST_T}, each element a record. */
	List<OrderSummary> summariesOf(long customerId);

	/**
	 * An {@code INDEX BY PLS_INTEGER} table, read with its keys, the product ids, in their order; as a
	 * {@code List<Integer>}, the keys would be lost.
	 */
	Map<Integer, Integer> quantitiesOf(long orderId);

	/**
	 * The same {@code INDEX BY PLS_INTEGER}, sent: each key a product's id, sparse as the ids are, reaches PL/SQL as it
	 * is, not renumbered from 1.
	 */
	int addItems(long orderId, Map<Integer, Integer> quantities);

	/**
	 * An {@code INDEX BY VARCHAR2(20)}, {@code QUANTITY_BY_SKU_T}, read with its keys, the SKUs, in the order Oracle keeps
	 * them.
	 */
	Map<String, Integer> quantitiesBySku(long orderId);

	/** The same, sent: an order placed by SKU. A {@code null} key is refused before the call, as PL/SQL has none. */
	long placeOrderBySku(long customerId, Map<String, Integer> quantities);

	/**
	 * An OBJECT with an attribute that is a collection of collections, {@code SHIPMENT_PLAN_T}: the order's SKUs, at most
	 * {@code perBox} to a box, each box a list.
	 */
	ShipmentPlan shipmentPlanOf(long orderId, int perBox);

	/** The same OBJECT, sent: the box, from 1, that holds the SKU, or 0. */
	int boxHolding(ShipmentPlan plan, String sku);

	/** A {@code SYS_REFCURSOR} returned, each row a record; {@code STATUS} read into the enum by its name. */
	List<OrderRow> ordersOf(long customerId);

	/**
	 * A cursor with a column that is a cursor, {@code CURSOR(...)}: each order with its items, read into a
	 * {@code List}; an order without items comes with an empty one. Each row's child cursor counts against the
	 * session's {@code OPEN_CURSORS} while it is open: see "A column that is a cursor" in the library's types guide.
	 */
	List<OrderWithItems> ordersWithItems(long customerId);

	/** An {@code OUT} cursor, each row a JavaBean; the enum sent by its name. */
	void searchOrders(OrderStatus status, PlsqlOut<List<OrderBean>> rows);

	/** A cursor of a single column, read into a list of its values. */
	List<String> skusOf(long orderId);
}
