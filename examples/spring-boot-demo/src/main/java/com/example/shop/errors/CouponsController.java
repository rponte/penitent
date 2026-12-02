package com.example.shop.errors;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The coupons over HTTP. The controller only calls the package: what the routine refuses, {@link CouponErrors}
 * turns into an HTTP status.
 */
@RestController
@RequestMapping("/coupons")
public class CouponsController {

	private final Coupons coupons;

	CouponsController(Coupons coupons) {
		this.coupons = coupons;
	}

	/** A new coupon: 201, or 409 for a code that exists. */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public void create(@RequestBody NewCoupon coupon) {
		coupons.createCoupon(coupon.code(), coupon.percentOff(), coupon.uses(), coupon.validUntil());
	}

	/** One use of the coupon: its discount, or 404, 409 or 410, as {@link CouponErrors} maps the routine's codes. */
	@PostMapping("/{code}/redemptions")
	public Redemption redeem(@PathVariable String code) {
		return new Redemption(coupons.redeem(code));
	}

	public record NewCoupon(String code, BigDecimal percentOff, int uses, LocalDate validUntil) {
	}

	public record Redemption(BigDecimal percentOff) {
	}
}
