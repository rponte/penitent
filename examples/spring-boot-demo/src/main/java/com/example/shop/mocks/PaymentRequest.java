package com.example.shop.mocks;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code PAYMENT_GATEWAY_PKG.PAYMENT_REQUEST_T}, a record of the package: what {@code FULFILL} asks the gateway to
 * charge. A stub and {@code verify} match it by value, field by field, and {@code eqIgnoringFields} leaves out
 * {@code requestedAt}, which {@code FULFILL} sets to the moment of the call and a test cannot predict.
 */
public record PaymentRequest(long orderId, BigDecimal amount, String currency, LocalDateTime requestedAt) {

	/** What {@code FULFILL} asks for an order, in reais, without the moment it asks. */
	public static PaymentRequest of(long orderId, String amount) {
		return new PaymentRequest(orderId, new BigDecimal(amount), "BRL", null);
	}
}
