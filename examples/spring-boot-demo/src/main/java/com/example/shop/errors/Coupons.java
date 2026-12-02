package com.example.shop.errors;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code COUPONS_PKG}, of {@code R__coupons_pkg.sql}. What the routine refuses arrives as a
 * {@code PlsqlRoutineRaisedException}, with the routine's code, without its sign, and its text: no
 * {@code SQLException} to unwrap, no {@code ORA-} text to parse. One code, an expired coupon, the application's
 * translator turns into {@link CouponExpiredException}.
 */
@PlsqlPackage("COUPONS_PKG")
public interface Coupons {

	/** A code that exists breaks the primary key inside the routine: a {@code PlsqlRoutineRaisedException}, code 1. */
	void createCoupon(String code, BigDecimal percentOff, int uses, LocalDate validUntil);

	/** The coupon's discount, one use taken; codes 20101, 20102, and 20103 as {@link CouponExpiredException}. */
	BigDecimal redeem(String code);
}
