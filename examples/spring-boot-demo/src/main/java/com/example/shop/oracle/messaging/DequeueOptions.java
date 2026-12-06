package com.example.shop.oracle.messaging;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * {@code DBMS_AQ.DEQUEUE_OPTIONS_T}, a record of Oracle's own package, as {@link DbmsAq#dequeue} sends it. Its other
 * fields, for a consumer of many, a message picked by its id, its correlation or a condition, are sent as
 * {@code NULL}.
 *
 * @param dequeueMode  {@link DbmsAq#REMOVE}
 * @param navigation   {@link DbmsAq#NEXT_MESSAGE}
 * @param visibility   {@link DbmsAq#ON_COMMIT}, the caller's transaction, or {@link DbmsAq#IMMEDIATE}
 * @param waitSeconds  {@code WAIT}, a name a record cannot give a component, as it is {@link Object#wait()}'s
 * @param deliveryMode {@link DbmsAq#PERSISTENT}
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html">
 *      DEQUEUE_OPTIONS_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlIgnoreAttributes(value = { "CONSUMER_NAME", "MSGID", "CORRELATION", "DEQ_CONDITION", "SIGNATURE",
		"TRANSFORMATION", "BUFMESG_PROP", "SHARDID" }, writesNull = true)
public record DequeueOptions(int dequeueMode, int navigation, int visibility, @PlsqlAttr("WAIT") int waitSeconds,
		int deliveryMode) {

	/** The next message, removed from the queue in the caller's transaction, waiting up to {@code seconds} for one. */
	public static DequeueOptions next(int seconds) {
		return new DequeueOptions(DbmsAq.REMOVE, DbmsAq.NEXT_MESSAGE, DbmsAq.ON_COMMIT, seconds, DbmsAq.PERSISTENT);
	}
}
