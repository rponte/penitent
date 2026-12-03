package com.example.shop.coordination;

import java.util.Map;
import java.util.Optional;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code ORDER_EVENTS_PKG}, of {@code R__order_events_pkg.sql}: the shop's events on a Transactional Event Queue, as
 * JSON documents, through {@code DBMS_AQ}. Each call takes part in the caller's transaction, as any other routine's:
 * an event published is seen once the transaction commits, and one consumed goes back to the queue when it rolls
 * back.
 */
@PlsqlPackage("ORDER_EVENTS_PKG")
public interface OrderEvents {

	/** Enqueues the event; the message's id, a {@code RAW(16)}. */
	byte[] publish(Map<String, Object> event);

	/** Dequeues the next event, waiting up to {@code waitSeconds} for one; empty when none came. */
	Optional<Map<String, Object>> nextEvent(int waitSeconds);
}
