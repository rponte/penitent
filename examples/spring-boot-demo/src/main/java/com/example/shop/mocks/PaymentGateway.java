package com.example.shop.mocks;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code PAYMENT_GATEWAY_PKG}, of {@code R__payment_gateway_pkg.sql}: another system, which {@code FULFILLMENT_PKG}
 * calls in PL/SQL. The application does not call it from Java; the interface is how the tests stub it, as
 * {@code penitent-test} stubs a routine through the interface that maps it.
 */
@PlsqlPackage("PAYMENT_GATEWAY_PKG")
public interface PaymentGateway {

	/** The gateway's authorization code in {@code authCode}; {@code -20300} for a card declined. */
	void charge(long orderId, BigDecimal amount, PlsqlOut<String> authCode);
}
