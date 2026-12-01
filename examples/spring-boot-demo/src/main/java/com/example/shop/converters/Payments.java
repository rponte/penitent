package com.example.shop.converters;

import java.util.UUID;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.convert.PlsqlConvert;

/**
 * {@code PAYMENTS_PKG}, of {@code R__payments_pkg.sql}: a routine of {@code NUMBER}s and {@code VARCHAR2}s, which this
 * interface declares as the domain's types. {@link Money} and {@link Sku} go through the converters that
 * {@link ConvertersConfiguration} gives every interface the starter registers; {@link PaymentStatus}, through the one
 * that {@code @PlsqlConvert} names where it is used.
 */
@PlsqlPackage("PAYMENTS_PKG")
public interface Payments {

	/** An enum by its name, a value object and a {@code UUID}, each sent to a plain Oracle type. */
	long pay(long orderId, PaymentMethod method, Money amount, UUID transactionId);

	/** An enum by its code, on the parameter: {@code REFUSED} goes as {@code 'R'}. */
	void setStatus(UUID transactionId, @PlsqlConvert(PaymentStatusConverter.class) PaymentStatus status);

	/** The same converter, on the method, for its return value: {@code 'A'} comes as {@code APPROVED}. */
	@PlsqlConvert(PaymentStatusConverter.class)
	PaymentStatus statusOf(UUID transactionId);

	/** A {@code %ROWTYPE}, each column through its conversion: see {@link Payment}. */
	Payment findPayment(UUID transactionId);

	/** {@code null} when the function returns NULL: the converter keeps it, as it is built with {@code ofNullable}. */
	Money totalPaid(long orderId);

	/** The SKU sent as it is: {@code " kb-01 "} finds nothing. */
	Money priceOf(Sku sku);
}
