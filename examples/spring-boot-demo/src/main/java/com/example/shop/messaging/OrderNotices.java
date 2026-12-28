package com.example.shop.messaging;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.transaction.annotation.Transactional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code ORDER_NOTICES_PKG}, of {@code R__order_notices_pkg.sql}: notices on {@code ORDER_NOTICES}, a queue that
 * several consumers subscribe to, {@code SHIPPING} and {@code BILLING}, each dequeuing its own copy by its name. A
 * notice goes to the {@link Recipient}s it names, or to every subscriber when it names none.
 *
 * <p>The recipients go as {@code SYS.AQ$_RECIPIENTS}, a schema collection of {@code SYS.AQ$_AGENT}, which the package
 * copies into {@code DBMS_AQ.MESSAGE_PROPERTIES_T}'s {@code RECIPIENT_LIST}. That field cannot be sent from Java: it
 * is a collection declared in {@code DBMS_AQ}, of a type Oracle evolved with {@code ALTER TYPE}, which the Oracle driver
 * cannot describe, and Penitent refuses it before the call, naming the field. {@code @Transactional}, as
 * {@link OrderEvents}: a notice is seen once the transaction commits.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/adque/index.html">
 *      Oracle's Transactional Event Queues and Advanced Queuing User's Guide</a>
 */
@Transactional
@PlsqlPackage("ORDER_NOTICES_PKG")
public interface OrderNotices {

	/** Enqueues the notice for {@code recipients}, or for every subscriber when empty; the message's id. */
	byte[] notify(OrderNotice notice, List<Recipient> recipients);

	/**
	 * Dequeues the next notice for {@code consumer} into {@code notice}, waiting up to {@code waitSeconds} for one;
	 * {@code false} when none came.
	 */
	boolean nextNotice(String consumer, int waitSeconds, PlsqlOut<OrderNotice> notice);

	/** Enqueues the notice for the subscribers named, or for every one when none is. */
	default byte[] notify(OrderNotice notice, String... subscribers) {
		return notify(notice, Arrays.stream(subscribers).map(Recipient::named).toList());
	}

	/** The next notice for {@code consumer}, waiting up to {@code waitSeconds} for one; empty when none came. */
	default Optional<OrderNotice> nextNotice(String consumer, int waitSeconds) {
		PlsqlOut<OrderNotice> notice = new PlsqlOut<>();
		return nextNotice(consumer, waitSeconds, notice) ? Optional.of(notice.get()) : Optional.empty();
	}
}
