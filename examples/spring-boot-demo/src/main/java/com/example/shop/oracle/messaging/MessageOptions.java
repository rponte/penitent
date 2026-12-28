package com.example.shop.oracle.messaging;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * What a publisher chooses of a message: {@code DBMS_AQ.MESSAGE_PROPERTIES_T}, a record of Oracle's own package, seen
 * from the side that writes it, as a parameter of {@code ORDER_EVENTS_PKG.PUBLISH} and of {@code DBMS_AQ.ENQUEUE}
 * itself, through {@link DbmsAq}. {@code DELAY}, {@code EXPIRATION} and {@code DELIVERY_MODE} are {@code NOT NULL} in
 * PL/SQL, so they are mapped, as primitives, and filled with the values the record starts with in PL/SQL, which
 * Penitent would refuse to send as {@code NULL}. Its other fields take a {@code NULL}: they are the queue's to fill, as
 * the attempts or the time it was enqueued, or ones this single-consumer queue takes none of, as
 * {@code RECIPIENT_LIST}, an {@code INDEX BY} of recipients, which the driver cannot send: Oracle evolved its element,
 * {@code SYS.AQ$_AGENT}, with {@code ALTER TYPE} (#653). They are ignored, and sent as {@code NULL}. A queue with
 * several consumers gets its recipients through a package, see {@link com.example.shop.messaging.OrderNotices}.
 *
 * @param delay        seconds before a consumer may see it: {@link DbmsAq#NO_DELAY} for none
 * @param expiration   seconds it may wait for a consumer: {@link DbmsAq#NEVER} for forever
 * @param correlation  an id of the application's, as an order's, that a consumer reads back
 * @param deliveryMode {@link DbmsAq#PERSISTENT}
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html#GUID-7232160F-22CF-4DF7-BAAF-96EDCC5CB452">
 *      MESSAGE_PROPERTIES_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlIgnoreAttributes(value = { "PRIORITY", "ATTEMPTS", "RECIPIENT_LIST", "EXCEPTION_QUEUE", "ENQUEUE_TIME", "STATE",
		"SENDER_ID", "ORIGINAL_MSGID", "SIGNATURE", "TRANSACTION_GROUP", "USER_PROPERTY", "SHARDID" }, writesNull = true)
public record MessageOptions(int delay, int expiration, String correlation, int deliveryMode) {

	/** No delay, no expiration and no correlation: what the record starts with in PL/SQL. */
	public static MessageOptions none() {
		return correlated(null);
	}

	public static MessageOptions correlated(String correlation) {
		return new MessageOptions(DbmsAq.NO_DELAY, DbmsAq.NEVER, correlation, DbmsAq.PERSISTENT);
	}

	public MessageOptions delayedBy(int seconds) {
		return new MessageOptions(seconds, expiration, correlation, deliveryMode);
	}
}
