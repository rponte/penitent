package com.example.shop.collections;

import java.math.BigDecimal;

/**
 * {@code ORDERS_PKG.ORDER_SUMMARY_REC}, a RECORD of the package, each element of the package's
 * {@code ORDER_SUMMARY_LIST_T}: mapped as an OBJECT is, by the names of its fields.
 */
public record OrderSummary(Long orderId, Integer items, BigDecimal total) {
}
