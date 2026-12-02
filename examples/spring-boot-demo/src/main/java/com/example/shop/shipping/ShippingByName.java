package com.example.shop.shipping;

import java.time.Duration;
import java.time.OffsetDateTime;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlParam;

/**
 * The same {@code SHIPPING_PKG}, bound by name: each Java parameter goes to the routine's parameter of its name, sent
 * as {@code TRANSIT_TIME(P_EXPRESS => ?)}. The order no longer matters, and a {@code DEFAULT} can be left out from
 * anywhere, which by position only the last ones can. The package's names have a {@code P_} prefix, which
 * {@code @PlsqlParam} states; without it, {@code express} would look for {@code EXPRESS}.
 *
 * <p>The application's binding stays by position, in {@code application.yaml}; this interface declares its own.
 */
@PlsqlPackage(value = "SHIPPING_PKG", bind = PlsqlBind.BY_NAME)
public interface ShippingByName {

	/** {@code p_carrier}, the first, left out, and {@code p_express} given: only by name. */
	Duration transitTime(@PlsqlParam("P_EXPRESS") boolean express);

	/** The parameters in an order of Java's own, the carrier left out. */
	long ship(@PlsqlParam("P_SHIPPED_AT") OffsetDateTime shippedAt, @PlsqlParam("P_ORDER_ID") long orderId,
			@PlsqlParam("P_TRACKING_CODE") String trackingCode);
}
