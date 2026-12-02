package com.example.shop.mocks;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code FULFILLMENT_PKG}, of {@code R__fulfillment_pkg.sql}. The application calls {@link #fulfill}; the tests also
 * stub {@link #checkStock} through this interface, which {@code fulfill} calls inside the package, in PL/SQL: a stub
 * is PL/SQL too, so it answers there as well.
 */
@PlsqlPackage("FULFILLMENT_PKG")
public interface Fulfillment {

	/** {@code PAID}, {@code BACKORDERED} or {@code PAYMENT_DECLINED}. */
	String fulfill(long orderId);

	/** Called by {@code fulfill}, inside the package. */
	boolean checkStock(long productId, int quantity);
}
