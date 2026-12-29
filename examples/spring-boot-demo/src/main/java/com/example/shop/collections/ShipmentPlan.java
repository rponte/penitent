package com.example.shop.collections;

import java.util.List;

/**
 * {@code SHIPMENT_PLAN_T}, an OBJECT type of the schema whose {@code BOXES} is a collection of collections,
 * {@code SKU_BOX_LIST_T}, a {@code TABLE OF SKU_LIST_T}: a {@code List} of {@code List}s, read and sent, an empty box an
 * empty list.
 */
public record ShipmentPlan(Long orderId, List<List<String>> boxes) {
}
