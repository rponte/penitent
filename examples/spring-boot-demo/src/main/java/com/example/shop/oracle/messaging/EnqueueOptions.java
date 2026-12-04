package com.example.shop.oracle.messaging;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * {@code DBMS_AQ.ENQUEUE_OPTIONS_T}, a record of Oracle's own package, as {@link DbmsAq#enqueue} sends it. Its other
 * fields, for a message placed before another or transformed, are sent as {@code NULL}.
 *
 * @param visibility   {@link DbmsAq#ON_COMMIT}, the caller's transaction, or {@link DbmsAq#IMMEDIATE}
 * @param deliveryMode {@link DbmsAq#PERSISTENT}
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html">
 *      ENQUEUE_OPTIONS_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlIgnoreAttributes(value = { "RELATIVE_MSGID", "SEQUENCE_DEVIATION", "TRANSFORMATION", "BUFMESG_PROP" },
		writesNull = true)
public record EnqueueOptions(int visibility, int deliveryMode) {

	/** Enqueued in the caller's transaction, kept on disk: what a record declared in PL/SQL starts as. */
	public static EnqueueOptions onCommit() {
		return new EnqueueOptions(DbmsAq.ON_COMMIT, DbmsAq.PERSISTENT);
	}
}
