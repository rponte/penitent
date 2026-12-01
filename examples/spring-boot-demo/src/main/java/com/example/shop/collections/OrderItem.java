package com.example.shop.collections;

import java.math.BigDecimal;

/**
 * {@code ORDER_ITEM_T}, the OBJECT type each element of {@code ORDER_ITEM_LIST_T} is: a {@code List<OrderItem>} is the
 * collection, sent and read. The unit price is the product's, which {@code PLACE_ORDER} looks up: one sent is ignored.
 */
public record OrderItem(Long productId, Integer quantity, BigDecimal unitPrice) {

	/** An item to order: the product and how many, the price left to the database. */
	public static OrderItem of(long productId, int quantity) {
		return new OrderItem(productId, quantity, null);
	}
}
