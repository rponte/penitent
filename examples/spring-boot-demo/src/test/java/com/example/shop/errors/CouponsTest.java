package com.example.shop.errors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 11, errors: what {@code COUPONS_PKG} refuses, as a {@code PlsqlRoutineRaisedException} with its code, as an
 * HTTP status through {@link CouponsController}, and as {@link CouponExpiredException} through the application's
 * translator; and a primary key broken inside the routine and through a {@code JdbcTemplate}. Each test creates what
 * it needs, and its transaction, which MockMvc's requests run in, is rolled back at its end.
 */
@DemoTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("Errors: a routine's codes as exceptions and HTTP statuses, a translator of the application's own,"
		+ " and a constraint inside and outside a routine")
class CouponsTest {

	static final LocalDate NEXT_YEAR = LocalDate.now().plusYears(1);

	@Autowired MockMvcTester http;
	@Autowired Coupons coupons;
	@Autowired CouponRepository repository;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	@Test
	@DisplayName("a coupon redeemed: 200, its discount, and one use taken")
	void redeemed() {
		// arrange
		coupons.createCoupon("WELCOME10", new BigDecimal("10"), 2, NEXT_YEAR);

		// act, assert
		assertThat(http.post().uri("/coupons/WELCOME10/redemptions"))
				.hasStatusOk()
				.bodyJson().extractingPath("$.percentOff").asNumber().isEqualTo(10);
		assertThat(jdbc.queryForObject("SELECT uses_left FROM coupons WHERE code = 'WELCOME10'", Integer.class))
				.isEqualTo(1);
	}

	@Test
	@DisplayName("RAISE_APPLICATION_ERROR as PlsqlRoutineRaisedException: the code without its sign, and the text alone")
	void the_routines_code_and_text() {
		// act, assert
		assertThatThrownBy(() -> coupons.redeem("NOPE"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> {
					assertThat(e.getCode()).isEqualTo(20101);
					assertThat(e.getReason()).isEqualTo("coupon NOPE does not exist");
					assertThat(e.getMessage()).startsWith("ORA-20101: coupon NOPE does not exist")
							.contains("SHOP.COUPONS_PKG");
				});
	}

	@Test
	@DisplayName("the routine's codes as HTTP statuses, with its text: 404 for -20101, 409 for -20102")
	void codes_as_http_statuses() {
		// arrange
		coupons.createCoupon("ONCE", new BigDecimal("5"), 1, NEXT_YEAR);
		coupons.redeem("ONCE");

		// act, assert
		assertThat(http.post().uri("/coupons/NOPE/redemptions"))
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon NOPE does not exist");
		assertThat(http.post().uri("/coupons/ONCE/redemptions"))
				.hasStatus(HttpStatus.CONFLICT)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon ONCE has no uses left");
	}

	@Test
	@DisplayName("a translator of the application's own: -20103 as CouponExpiredException, and 410 over HTTP")
	void the_applications_translator() {
		// arrange
		repository.insert("OLD", new BigDecimal("20"), 5, LocalDate.parse("2020-01-31"));

		// act, assert
		assertThatThrownBy(() -> coupons.redeem("OLD"))
				.isInstanceOf(CouponExpiredException.class)
				.hasMessage("coupon OLD expired on 2020-01-31")
				.cause().isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
						e -> assertThat(e.getCode()).isEqualTo(20103));
		assertThat(http.post().uri("/coupons/OLD/redemptions"))
				.hasStatus(HttpStatus.GONE)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon OLD expired on 2020-01-31");
	}

	@Test
	@DisplayName("a primary key broken inside the routine is the routine's error, code 1: 409 over HTTP")
	void a_constraint_inside_the_routine() {
		// arrange
		coupons.createCoupon("TWICE", new BigDecimal("10"), 1, NEXT_YEAR);

		// act, assert
		assertThatThrownBy(() -> coupons.createCoupon("TWICE", new BigDecimal("15"), 1, NEXT_YEAR))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(1));
		assertThat(http.post().uri("/coupons").contentType(MediaType.APPLICATION_JSON).content("""
				{
				  "code": "TWICE",
				  "percentOff": 15,
				  "uses": 1,
				  "validUntil": "%s"
				}
				""".formatted(NEXT_YEAR)))
				.hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	@DisplayName("the same without Spring's translator: an interface of the core alone, code 1 too")
	void a_constraint_inside_the_routine_without_spring() {
		// arrange: the core's interface, with its default translator, on the test's transaction
		Coupons core = PlsqlPackages.create(Coupons.class, new TransactionAwareDataSourceProxy(dataSource));
		core.createCoupon("CORE", new BigDecimal("10"), 1, NEXT_YEAR);

		// act, assert
		assertThatThrownBy(() -> core.createCoupon("CORE", new BigDecimal("15"), 1, NEXT_YEAR))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(1));
	}

	@Test
	@DisplayName("the same primary key through a JdbcTemplate: Spring's DuplicateKeyException")
	void a_constraint_through_a_jdbc_template() {
		// arrange
		repository.insert("PLAIN", new BigDecimal("10"), 1, NEXT_YEAR);

		// act, assert
		assertThatThrownBy(() -> repository.insert("PLAIN", new BigDecimal("15"), 1, NEXT_YEAR))
				.isInstanceOf(DuplicateKeyException.class)
				.isInstanceOf(DataIntegrityViolationException.class);
	}
}
