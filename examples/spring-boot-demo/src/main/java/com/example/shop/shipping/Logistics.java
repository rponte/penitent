package com.example.shop.shipping;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code LOGISTICS}, a synonym of {@code SHOP} for its own {@code SHIPPING_PKG}, of {@code R__logistics_synonym.sql}:
 * the interface names the synonym, as the application's code already calls it, and Penitent resolves it to the
 * package. The call goes through the synonym, as PL/SQL's does.
 */
@PlsqlPackage("LOGISTICS")
public interface Logistics {

	/** The carrier of the shipment with this tracking code. */
	String carrierOf(String trackingCode);
}
