package com.example.shop.collections;

import java.math.BigDecimal;

/** A row of the cursor {@code ORDERS_OF} opens, matched by column name: {@code ID}, {@code STATUS}, {@code TOTAL}. */
public record OrderRow(Long id, OrderStatus status, BigDecimal total) {
}
