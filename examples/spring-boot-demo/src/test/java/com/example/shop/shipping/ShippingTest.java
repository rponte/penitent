package com.example.shop.shipping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Example 9, more of what real schemas have: {@link Shipping} and {@link ShippingByName} call {@code SHIPPING_PKG},
 * {@link Logistics} the same package through a synonym of its own schema, and {@link Rates} another schema's package
 * through a synonym, with overloads, {@code DEFAULT}s, binding by position and by name, a time zone, intervals, and a
 * {@code CLOB} and a {@code BLOB} above 32 KB. Each test creates what it needs, and its transaction is
 * rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("More of what real schemas have: overloads, DEFAULTs, by name, a synonym, time zones, intervals and LOBs")
class ShippingTest {

	/** Above the 32,767 bytes a PL/SQL VARCHAR2 or RAW holds. */
	static final int ABOVE_32_KB = 100_000;

	@Autowired Shipping shipping;
	@Autowired ShippingByName byName;
	@Autowired Logistics logistics;
	@Autowired Rates rates;
	@Autowired JdbcTemplate jdbc;

	long order;

	@BeforeEach
	void an_order() {
		jdbc.update("INSERT INTO customers (name) VALUES ('Caio Shipping')");
		long customer = jdbc.queryForObject("SELECT id FROM customers WHERE name = 'Caio Shipping'", Long.class);
		jdbc.update("INSERT INTO orders (customer_id) VALUES (?)", customer);
		order = jdbc.queryForObject("SELECT MAX(id) FROM orders WHERE customer_id = ?", Long.class, customer);
	}

	@Test
	@DisplayName("a DEFAULT left out at the end of the list, by position, and given by another method")
	void a_default_left_out() {
		// arrange
		OffsetDateTime now = OffsetDateTime.parse("2026-12-02T10:00-03:00");

		// act
		long byPost = shipping.ship(order, "BR-901", now);
		long byCourier = shipping.ship(order, "BR-902", now, "COURIER");

		// assert
		assertThat(shipping.carrierOf(byPost)).isEqualTo("POST");
		assertThat(shipping.carrierOf(byCourier)).isEqualTo("COURIER");
	}

	@Test
	@DisplayName("overloads: a long picks the version that takes a NUMBER, a String the one that takes a VARCHAR2")
	void overloads() {
		// arrange
		long shipment = shipping.ship(order, "BR-903", OffsetDateTime.parse("2026-12-02T10:00-03:00"), "COURIER");

		// act
		String byId = shipping.carrierOf(shipment);
		String byCode = shipping.carrierOf("BR-903");
		String unknown = shipping.carrierOf("BR-000");

		// assert
		assertThat(byId).isEqualTo("COURIER");
		assertThat(byCode).isEqualTo("COURIER");
		assertThat(unknown).isNull();
	}

	@Test
	@DisplayName("an INTERVAL DAY TO SECOND as a Duration; by position, only the last DEFAULTs can be left out")
	void an_interval_by_position() {
		// act
		Duration post = shipping.transitTime();
		Duration courier = shipping.transitTime("COURIER");
		Duration postExpress = shipping.transitTime("POST", true);

		// assert
		assertThat(post).isEqualTo(Duration.ofDays(5));
		assertThat(courier).isEqualTo(Duration.ofDays(2));
		assertThat(postExpress).isEqualTo(Duration.ofHours(60));
	}

	@Test
	@DisplayName("by name: the first DEFAULT left out and the second given, and the parameters in Java's own order")
	void by_name() {
		// act
		Duration express = byName.transitTime(true);
		long shipment = byName.ship(OffsetDateTime.parse("2026-12-02T10:00-03:00"), order, "BR-904");

		// assert
		assertThat(express).isEqualTo(Duration.ofHours(60));
		assertThat(shipping.carrierOf(shipment)).isEqualTo("POST");
		assertThat(jdbc.queryForObject("SELECT order_id FROM shipments WHERE id = ?", Long.class, shipment))
				.isEqualTo(order);
	}

	@Test
	@DisplayName("a private synonym for a package of SHOP's own, editioned with it by PlsqlMocks.prepare")
	void a_synonym_for_a_package_of_its_own() {
		// arrange
		shipping.ship(order, "BR-908", OffsetDateTime.parse("2026-12-02T10:00-03:00"), "COURIER");

		// act
		String carrier = logistics.carrierOf("BR-908");

		// assert
		assertThat(carrier).isEqualTo("COURIER");
		assertThat(jdbc.queryForObject("SELECT editionable FROM user_objects WHERE object_name = 'LOGISTICS'",
				String.class)).as("the synonym, editioned along with SHIPPING_PKG").isEqualTo("Y");
	}

	@Test
	@DisplayName("a synonym for a package of another schema, which SHOP may execute and does not own")
	void a_synonym_for_another_schema() {
		// act
		BigDecimal byCourier = rates.priceOf("COURIER", new BigDecimal("2.5"));
		BigDecimal byPigeon = rates.priceOf("PIGEON", new BigDecimal("2.5"));

		// assert: 25.00 + 3 kilograms started at 4.00
		assertThat(byCourier).isEqualByComparingTo("37.00");
		assertThat(byPigeon).isNull();
	}

	@Test
	@DisplayName("a TIMESTAMP WITH TIME ZONE as an OffsetDateTime: the offset sent is the offset read")
	void a_time_zone() {
		// arrange
		long fromSaoPaulo = shipping.ship(order, "BR-906", OffsetDateTime.parse("2026-12-02T18:00-03:00"));
		long fromLisbon = shipping.ship(order, "PT-907", OffsetDateTime.parse("2026-12-02T18:00Z"));

		// act
		OffsetDateTime inSaoPaulo = shipping.estimatedArrival(fromSaoPaulo);
		OffsetDateTime inLisbon = shipping.estimatedArrival(fromLisbon);

		// assert
		assertThat(inSaoPaulo).isEqualTo(OffsetDateTime.parse("2026-12-07T18:00-03:00"));
		assertThat(inLisbon).isEqualTo(OffsetDateTime.parse("2026-12-07T18:00Z"));
	}

	@Test
	@DisplayName("an INTERVAL YEAR TO MONTH sent as a Period")
	void a_period() {
		// act
		LocalDate ends = shipping.warrantyEnds(LocalDate.parse("2026-12-02"), Period.ofYears(1).plusMonths(6));

		// assert
		assertThat(ends).isEqualTo(LocalDate.parse("2028-06-01"));
	}

	@Test
	@DisplayName("a CLOB and a BLOB above 32 KB, as a String and a byte[], both ways")
	void lobs_above_32_kb() {
		// arrange
		long shipment = shipping.ship(order, "BR-908", OffsetDateTime.parse("2026-12-02T10:00-03:00"));
		String packingList = "1 x Wireless mouse, SKU MOUSE-908\n".repeat(ABOVE_32_KB / 34 + 1);
		byte[] label = new byte[ABOVE_32_KB];
		new Random(908).nextBytes(label);

		// act
		shipping.savePackingList(shipment, packingList);
		shipping.saveLabel(shipment, label);

		// assert
		assertThat(shipping.packingListOf(shipment)).hasSizeGreaterThan(ABOVE_32_KB).isEqualTo(packingList);
		assertThat(shipping.labelOf(shipment)).isEqualTo(label);
	}

	@Test
	@DisplayName("a VARCHAR2 parameter holds 32 KB: above it, refused before the call, pointing to a CLOB")
	void a_varchar2_above_32_kb() {
		// arrange
		String tooLong = "X".repeat(ABOVE_32_KB);
		OffsetDateTime now = OffsetDateTime.parse("2026-12-02T10:00-03:00");

		// act, assert
		assertThatThrownBy(() -> shipping.ship(order, tooLong, now))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("P_TRACKING_CODE of SHOP.SHIPPING_PKG.SHIP is a VARCHAR2, which PL/SQL holds up to"
						+ " 32,767 bytes in the database's character set, and the value is 100,000: declare the"
						+ " parameter a CLOB");
	}
}
