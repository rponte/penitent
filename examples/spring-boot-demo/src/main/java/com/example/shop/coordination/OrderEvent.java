package com.example.shop.coordination;

/**
 * An event of the shop's, {@code ORDER_EVENTS_PKG.ORDER_EVENT_T}: the package writes it to {@code ORDER_EVENTS} as a
 * plain JSON document, {@code {"type":"ORDER_PAID","orderId":81}}, and reads it back. {@code orderId} is a
 * {@code Long}: the {@code OUT} is read even when no event came, its fields {@code NULL}, as a {@code RECORD} is never
 * {@code NULL}.
 */
public record OrderEvent(String type, Long orderId) {

	public static OrderEvent paid(long orderId) {
		return new OrderEvent("ORDER_PAID", orderId);
	}
}
