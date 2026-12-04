package com.example.shop.coordination;

import java.util.Optional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.convert.PlsqlConvert;

/**
 * {@code ORDER_EVENTS_PKG}, of {@code R__order_events_pkg.sql}: the shop's events on a Transactional Event Queue,
 * through {@code DBMS_AQ}. The application publishes and reads an {@link OrderEvent}; {@link OrderEventJson}, a
 * converter, writes it as the {@code JSON} document the queue holds, which any other consumer reads as plain JSON.
 * Each call takes part in the caller's transaction, as any other routine's: an event published is seen once the
 * transaction commits, and one consumed goes back to the queue when it rolls back.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_AQ.html">
 *      DBMS_AQ, in Oracle's PL/SQL Packages and Types Reference</a>
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/adque/index.html">
 *      Oracle's Transactional Event Queues and Advanced Queuing User's Guide</a>
 */
@PlsqlPackage("ORDER_EVENTS_PKG")
public interface OrderEvents {

	/** Enqueues the event; the message's id, a {@code RAW(16)}. */
	byte[] publish(@PlsqlConvert(OrderEventJson.class) OrderEvent event);

	/** Enqueues the event with the options given, an overload of the routine's. */
	byte[] publish(@PlsqlConvert(OrderEventJson.class) OrderEvent event, MessageOptions options);

	/** Dequeues the next event, waiting up to {@code waitSeconds} for one; empty when none came. */
	@PlsqlConvert(OrderEventJson.class)
	Optional<OrderEvent> nextEvent(int waitSeconds);

	/** The same, with the message's properties read into an {@code OUT}, every field {@code null} when none came. */
	@PlsqlConvert(OrderEventJson.class)
	Optional<OrderEvent> nextEvent(int waitSeconds, PlsqlOut<MessageProperties> properties);
}
