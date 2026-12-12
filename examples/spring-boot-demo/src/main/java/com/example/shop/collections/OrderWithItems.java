package com.example.shop.collections;

import java.util.List;

/**
 * A row of the cursor {@code ORDERS_WITH_ITEMS} opens, matched by column name: {@code ID}, {@code STATUS}, and
 * {@code ITEMS}, a column that is a cursor, whose rows are read into {@link OrderItem}s by their columns'
 * names, {@code PRODUCT_ID}, {@code QUANTITY} and {@code UNIT_PRICE}.
 */
public record OrderWithItems(Long id, OrderStatus status, List<OrderItem> items) {
}
