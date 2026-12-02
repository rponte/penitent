package com.example.shop.shipping;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code LOGISTICS}, a synonym for {@code SHIPPING_PKG}, of {@code R__logistics_synonym.sql}: the interface names the
 * synonym, as the application's code already calls it, and Penitent resolves it to the package, private, public or
 * chained. The call goes through the synonym, as PL/SQL's does.
 */
@PlsqlPackage("LOGISTICS")
public interface Logistics {

	String carrierOf(String trackingCode);
}
