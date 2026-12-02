package com.example.shop.errors;

/**
 * An exception of the application's domain, for {@code COUPONS_PKG}'s {@code -20103}: the application's translator,
 * in {@link ErrorsConfiguration}, throws it instead of a {@code PlsqlRoutineRaisedException}, which stays its cause.
 */
public class CouponExpiredException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public CouponExpiredException(String reason, Throwable cause) {
		super(reason, cause);
	}
}
