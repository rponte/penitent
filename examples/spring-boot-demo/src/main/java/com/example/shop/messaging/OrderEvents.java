package com.example.shop.messaging;

import java.util.Optional;

import org.springframework.transaction.annotation.Transactional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

import com.example.shop.oracle.messaging.MessageOptions;
import com.example.shop.oracle.messaging.MessageProperties;

/**
 * {@code ORDER_EVENTS_PKG}, of {@code R__order_events_pkg.sql}: the shop's events on a Transactional Event Queue,
 * through {@code DBMS_AQ}. The application publishes and reads an {@link OrderEvent}, the package's
 * {@code ORDER_EVENT_T} record, and the package writes and reads it as the {@code JSON} document the queue holds,
 * which any other consumer reads as plain JSON: the format stays in the database, and Java needs no JSON library.
 * {@code @Transactional}: each call takes part in the caller's transaction, a service's, say, and opens one of its
 * own when there is none, so it is committed as it ends whether the pool is in auto-commit or not. An event published
 * is seen once the transaction commits, and one consumed goes back to the queue when it rolls back.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_AQ.html">
 *      DBMS_AQ, in Oracle's PL/SQL Packages and Types Reference</a>
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/adque/index.html">
 *      Oracle's Transactional Event Queues and Advanced Queuing User's Guide</a>
 */
@Transactional
@PlsqlPackage("ORDER_EVENTS_PKG")
public interface OrderEvents {

	/** Enqueues the event, which the package writes as a JSON document; the message's id, a {@code RAW(16)}. */
	byte[] publish(OrderEvent event);

	/** Enqueues the event with the options given, an overload of the routine's. */
	byte[] publish(OrderEvent event, MessageOptions options);

	/**
	 * Dequeues the next event into {@code event}, waiting up to {@code waitSeconds} for one; {@code false} when none
	 * came, as a PL/SQL {@code RECORD} is never {@code NULL} and cannot say so itself.
	 */
	boolean nextEvent(int waitSeconds, PlsqlOut<OrderEvent> event);

	/** The same, with the message's properties read into an {@code OUT}, every field {@code null} when none came. */
	boolean nextEvent(int waitSeconds, PlsqlOut<OrderEvent> event, PlsqlOut<MessageProperties> properties);

	/** The next event, waiting up to {@code waitSeconds} for one; empty when none came. */
	default Optional<OrderEvent> nextEvent(int waitSeconds) {
		PlsqlOut<OrderEvent> event = new PlsqlOut<>();
		return nextEvent(waitSeconds, event) ? Optional.of(event.get()) : Optional.empty();
	}
}
