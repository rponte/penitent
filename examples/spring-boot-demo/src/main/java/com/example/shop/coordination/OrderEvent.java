package com.example.shop.coordination;

/**
 * An event of the shop's, as the application sees it: {@link OrderEventJson} writes it to {@code ORDER_EVENTS} as a
 * plain JSON document, {@code {"type":"ORDER_PAID","orderId":81}}, and reads it back.
 */
public record OrderEvent(String type, long orderId) {

	public static OrderEvent paid(long orderId) {
		return new OrderEvent("ORDER_PAID", orderId);
	}
}
