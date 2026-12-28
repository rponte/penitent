package com.example.shop.messaging;

/**
 * A notice about an order, {@code ORDER_NOTICE_T}, an OBJECT type of the schema: the payload of {@code ORDER_NOTICES},
 * a queue that several consumers subscribe to.
 */
public record OrderNotice(Long orderId, String note) {
}
