package com.example.newerrelease;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code COUPONS_PKG} as a newer release of the application maps it, with {@code EXPIRE}, a routine the schema does
 * not have yet: what a deploy of the application before its migrations, or against the wrong schema, would start
 * with. {@code StartupValidationTest} adds this package to the application's, so that the starter registers it and
 * the validation at startup refuses it.
 *
 * <p>It lives outside {@code com.example.shop}, at the top level, so that no other test's application, which scans
 * {@code com.example.shop}, registers it, nor {@code spring-boot:test-run}.
 */
@PlsqlPackage("COUPONS_PKG")
public interface CouponsOfANewerRelease {

	BigDecimal redeem(String code);

	/** Not in {@code COUPONS_PKG} yet. */
	void expire(String code);
}
