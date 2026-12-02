package com.example.shop.shipping;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code RATES}, a synonym of {@code SHOP} for {@code CARRIERS.RATES_PKG}, a package of another team's schema, of
 * {@code R__rates_synonym.sql}: the interface names the synonym, as the application's SQL and PL/SQL already do, and
 * never the other schema. Penitent resolves the synonym to read the routine's signature, which {@code SHOP}'s
 * {@code EXECUTE} on the package lets it see, and calls through the synonym, as PL/SQL does: pointed to another
 * package, it reaches that one on the next call.
 */
@PlsqlPackage("RATES")
public interface Rates {

	/** The price of shipping a parcel; {@code null} for a carrier without rates. */
	BigDecimal priceOf(String carrier, BigDecimal weightKg);
}
