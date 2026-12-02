package com.example.shop.errors;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The same {@code INSERT} as {@code COUPONS_PKG.CREATE_COUPON}, with plain SQL: here a primary key broken is Spring's
 * {@code DuplicateKeyException}, a {@code DataIntegrityViolationException}, as for any {@code JdbcTemplate}; inside the
 * routine, it is the routine's error.
 */
@Repository
public class CouponRepository {

	private final JdbcTemplate jdbc;

	CouponRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(String code, BigDecimal percentOff, int uses, LocalDate validUntil) {
		jdbc.update("INSERT INTO coupons (code, percent_off, uses_left, valid_until) VALUES (?, ?, ?, ?)", code,
				percentOff, uses, validUntil);
	}
}
