package com.example.shop.converters;

import java.util.UUID;

import io.github.rponte.penitent.convert.PlsqlConvert;

/**
 * A row of {@code PAYMENTS}, as {@code payments%ROWTYPE}: each column through its own conversion, an enum by its name,
 * an enum by its code with {@code @PlsqlConvert} on the component, a {@link Money} through the application's converter,
 * and a {@code UUID}, which Penitent reads from the text without one.
 */
public record Payment(Long id, Long orderId, PaymentMethod method,
		@PlsqlConvert(PaymentStatusConverter.class) PaymentStatus status, Money amount, UUID transactionId) {
}
