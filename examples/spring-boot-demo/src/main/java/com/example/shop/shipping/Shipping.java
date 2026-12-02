package com.example.shop.shipping;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code SHIPPING_PKG}, of {@code R__shipping_pkg.sql}, by position, the default: each Java parameter goes to the
 * routine's parameter in the same place. What real schemas have, and how each maps:
 *
 * <ul>
 * <li><b>a {@code DEFAULT}:</b> one method for each way of calling the routine, leaving out the last parameters;
 * <li><b>overloads:</b> the Java signature picks the version, as PL/SQL does;
 * <li><b>{@code TIMESTAMP WITH TIME ZONE}</b> as an {@code OffsetDateTime}, its offset kept, and the intervals as a
 * {@code Duration} and a {@code Period};
 * <li><b>a {@code CLOB} and a {@code BLOB}</b> as a {@code String} and a {@code byte[]}, of any size.
 * </ul>
 */
@PlsqlPackage("SHIPPING_PKG")
public interface Shipping {

	/** {@code p_carrier} left out: the database takes its {@code DEFAULT}, {@code 'POST'}. */
	long ship(long orderId, String trackingCode, OffsetDateTime shippedAt);

	/** The same function, with the carrier. */
	long ship(long orderId, String trackingCode, OffsetDateTime shippedAt, String carrier);

	/** {@code carrier_of(p_shipment_id NUMBER)}: a {@code long} picks the version that takes a {@code NUMBER}. */
	String carrierOf(long shipmentId);

	/** {@code carrier_of(p_tracking_code VARCHAR2)}: a {@code String}, the one that takes a {@code VARCHAR2}. */
	String carrierOf(String trackingCode);

	/** Both parameters left out: the post, not express. An {@code INTERVAL DAY TO SECOND} is a {@code Duration}. */
	Duration transitTime();

	/** {@code p_express} left out. To give it without the carrier, bind by name, as {@link ShippingByName} does. */
	Duration transitTime(String carrier);

	/** Both given. */
	Duration transitTime(String carrier, boolean express);

	/** A {@code TIMESTAMP WITH TIME ZONE} computed in PL/SQL, at the offset the shipment was stored with. */
	OffsetDateTime estimatedArrival(long shipmentId);

	/** An {@code INTERVAL YEAR TO MONTH} sent as a {@code Period}. */
	LocalDate warrantyEnds(LocalDate deliveredOn, Period warranty);

	/** A {@code CLOB}: a {@code String} of any size, above PL/SQL's 32 KB sent in a temporary LOB. */
	void savePackingList(long shipmentId, String packingList);

	String packingListOf(long shipmentId);

	/** A {@code BLOB}: a {@code byte[]} of any size. */
	void saveLabel(long shipmentId, byte[] label);

	byte[] labelOf(long shipmentId);
}
