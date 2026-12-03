package com.example.shop.coordination;

import java.util.Map;
import java.util.Optional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code ORDER_EVENTS_PKG}, of {@code R__order_events_pkg.sql}: the shop's events on a Transactional Event Queue, as
 * JSON documents, through {@code DBMS_AQ}. Each call takes part in the caller's transaction, as any other routine's:
 * an event published is seen once the transaction commits, and one consumed goes back to the queue when it rolls
 * back.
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
	byte[] publish(Map<String, Object> event);

	/** Enqueues the event with the options given, an overload of the routine's. */
	byte[] publish(Map<String, Object> event, MessageOptions options);

	/** Dequeues the next event, waiting up to {@code waitSeconds} for one; empty when none came. */
	Optional<Map<String, Object>> nextEvent(int waitSeconds);

	/** The same, with the message's properties read into an {@code OUT}, every field {@code null} when none came. */
	Optional<Map<String, Object>> nextEvent(int waitSeconds, PlsqlOut<MessageProperties> properties);
}
