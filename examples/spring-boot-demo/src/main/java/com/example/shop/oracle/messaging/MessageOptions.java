package com.example.shop.oracle.messaging;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * What a publisher chooses of a message: {@code DBMS_AQ.MESSAGE_PROPERTIES_T}, a record of Oracle's own package, seen
 * from the side that writes it, as a parameter of {@code ORDER_EVENTS_PKG.PUBLISH} and of {@code DBMS_AQ.ENQUEUE}
 * itself, through {@link DbmsAq}. Its other fields are the queue's to fill, as the attempts or the time it was
 * enqueued, or ones Penitent does not send, as {@code RECIPIENT_LIST}, an {@code INDEX BY} (#227): they are ignored,
 * and sent as {@code NULL}, which {@code ENQUEUE} accepts, as it accepts a {@code NULL} delay and expiration.
 *
 * @param delay       seconds before a consumer may see it; none when {@code null}
 * @param expiration  seconds it may wait for a consumer; forever when {@code null}
 * @param correlation an id of the application's, as an order's, that a consumer reads back
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html#GUID-7232160F-22CF-4DF7-BAAF-96EDCC5CB452">
 *      MESSAGE_PROPERTIES_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlIgnoreAttributes(value = { "PRIORITY", "ATTEMPTS", "RECIPIENT_LIST", "EXCEPTION_QUEUE", "ENQUEUE_TIME", "STATE",
		"SENDER_ID", "ORIGINAL_MSGID", "SIGNATURE", "TRANSACTION_GROUP", "USER_PROPERTY", "DELIVERY_MODE",
		"SHARDID" }, writesNull = true)
public record MessageOptions(Integer delay, Integer expiration, String correlation) {

	public static MessageOptions correlated(String correlation) {
		return new MessageOptions(null, null, correlation);
	}

	public MessageOptions delayedBy(int seconds) {
		return new MessageOptions(seconds, expiration, correlation);
	}
}
