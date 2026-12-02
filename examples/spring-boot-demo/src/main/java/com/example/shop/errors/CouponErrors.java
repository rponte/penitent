package com.example.shop.errors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * What {@code COUPONS_PKG} refuses, as HTTP: a {@code ProblemDetail} with the routine's text, and a status chosen by
 * the routine's code, which {@code PlsqlRoutineRaisedException} gives without its sign. The text is the routine's own,
 * without the {@code ORA-} prefix and the PL/SQL stack, which stay in {@code getMessage()} for the log.
 */
@RestControllerAdvice(assignableTypes = CouponsController.class)
class CouponErrors {

	@ExceptionHandler
	ProblemDetail routineRefused(PlsqlRoutineRaisedException e) {
		HttpStatus status = switch (e.getCode()) {
		case 20101 -> HttpStatus.NOT_FOUND;
		case 20102 -> HttpStatus.CONFLICT;
		// ORA-00001: the INSERT inside the routine broke the primary key
		case 1 -> HttpStatus.CONFLICT;
		default -> HttpStatus.UNPROCESSABLE_CONTENT;
		};
		return ProblemDetail.forStatusAndDetail(status, e.getReason());
	}

	/** The application's own exception, which its translator gives for an expired coupon. */
	@ExceptionHandler
	ProblemDetail expired(CouponExpiredException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.GONE, e.getMessage());
	}
}
