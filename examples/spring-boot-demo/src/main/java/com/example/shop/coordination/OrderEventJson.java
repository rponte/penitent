package com.example.shop.coordination;

import io.github.rponte.penitent.convert.PlsqlConverter;
import tools.jackson.databind.json.JsonMapper;

/**
 * An {@link OrderEvent} as JSON text, with Jackson: Penitent carries the text to and from {@code ORDER_EVENTS_PKG}'s
 * {@code JSON} parameters, so what the queue holds is a plain document any consumer reads.
 */
public class OrderEventJson implements PlsqlConverter<OrderEvent, String> {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Override
	public String toDatabase(OrderEvent event) {
		return event == null ? null : JSON.writeValueAsString(event);
	}

	@Override
	public OrderEvent fromDatabase(String json) {
		return json == null ? null : JSON.readValue(json, OrderEvent.class);
	}
}
