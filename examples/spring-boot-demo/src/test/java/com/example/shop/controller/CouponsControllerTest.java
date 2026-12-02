package com.example.shop.controller;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.doRaise;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static io.github.rponte.penitent.mock.PredefinedError.DUP_VAL_ON_INDEX;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.example.shop.DemoTest;
import com.example.shop.errors.Coupons;
import com.example.shop.errors.CouponsController;

import io.github.rponte.penitent.mock.PlsqlMocks;
import io.github.rponte.penitent.mock.spring.EnablePlsqlMocks;

/**
 * Example 14, a controller tested with mocks: {@link CouponsController}, of example 11, through MockMvc, with
 * {@code COUPONS_PKG}'s routines stubbed by {@code penitent-test}. The test says what each routine answers, a value
 * or an error, without the rows the real package would need nor its rules; everything else is real: the interface,
 * the call, the application's translator and the controller's mapping of errors to HTTP.
 *
 * <p>A stub is PL/SQL, compiled in an edition of the test's own, which only this test sees and which goes when it
 * ends: the application calls the routine as always, and the database answers with the stub.
 */
@DemoTest
@EnablePlsqlMocks
@AutoConfigureMockMvc
@DisplayName("A controller tested with mocks: the coupons over HTTP, COUPONS_PKG's routines stubbed")
class CouponsControllerTest {

	static final LocalDate NEXT_YEAR = LocalDate.now().plusYears(1);

	@Autowired MockMvcTester http;
	@Autowired PlsqlMocks mocks;
	@Autowired JdbcTemplate jdbc;

	/** Records the calls for {@code when} and {@code verify}; it answers nothing itself, the database does. */
	Coupons coupons;

	@BeforeEach
	void mock_the_package() {
		coupons = mocks.mock(Coupons.class);
	}

	@Test
	@DisplayName("a redemption: the discount the stub returns, with no coupon in the table")
	void redeemed() {
		// arrange
		when(coupons.redeem("WELCOME10")).thenReturn(new BigDecimal("10"));

		// act, assert
		assertThat(http.post().uri("/coupons/WELCOME10/redemptions"))
				.hasStatusOk()
				.bodyJson().extractingPath("$.percentOff").asNumber().isEqualTo(10);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM coupons", Integer.class)).isZero();
	}

	@Test
	@DisplayName("the routine's errors, raised by stubs, as the controller's HTTP statuses: 404, 409 and 410")
	void errors_as_http_statuses() {
		// arrange: what the real package needs rows, a used-up coupon or a date in the past for
		when(coupons.redeem("NOPE")).thenThrow(-20101, "coupon NOPE does not exist");
		when(coupons.redeem("ONCE")).thenThrow(-20102, "coupon ONCE has no uses left");
		when(coupons.redeem("OLD")).thenThrow(-20103, "coupon OLD expired on 2020-01-31");

		// act, assert
		assertThat(http.post().uri("/coupons/NOPE/redemptions"))
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon NOPE does not exist");
		assertThat(http.post().uri("/coupons/ONCE/redemptions"))
				.hasStatus(HttpStatus.CONFLICT)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon ONCE has no uses left");
		// through the application's translator, as CouponExpiredException
		assertThat(http.post().uri("/coupons/OLD/redemptions"))
				.hasStatus(HttpStatus.GONE)
				.bodyJson().extractingPath("$.detail").isEqualTo("coupon OLD expired on 2020-01-31");
	}

	@Test
	@DisplayName("a coupon created: 201, and verify says the routine got what the request sent")
	void created() {
		// arrange
		doNothing().when(coupons).createCoupon("SUMMER", new BigDecimal("15"), 3, NEXT_YEAR);

		// act, assert
		assertThat(http.post().uri("/coupons").contentType(MediaType.APPLICATION_JSON).content("""
				{
				  "code": "SUMMER",
				  "percentOff": 15,
				  "uses": 3,
				  "validUntil": "%s"
				}
				""".formatted(NEXT_YEAR)))
				.hasStatus(HttpStatus.CREATED);
		verify(coupons).createCoupon("SUMMER", new BigDecimal("15"), 3, NEXT_YEAR);
		verify(coupons, never()).createCoupon("WINTER", new BigDecimal("15"), 3, NEXT_YEAR);
	}

	@Test
	@DisplayName("an Oracle error raised by a stub, DUP_VAL_ON_INDEX, as the real INSERT would: 409")
	void a_duplicate_code() {
		// arrange
		doRaise(DUP_VAL_ON_INDEX).when(coupons).createCoupon("SUMMER", new BigDecimal("15"), 3, NEXT_YEAR);

		// act, assert
		assertThat(http.post().uri("/coupons").contentType(MediaType.APPLICATION_JSON).content("""
				{
				  "code": "SUMMER",
				  "percentOff": 15,
				  "uses": 3,
				  "validUntil": "%s"
				}
				""".formatted(NEXT_YEAR)))
				.hasStatus(HttpStatus.CONFLICT);
	}
}
