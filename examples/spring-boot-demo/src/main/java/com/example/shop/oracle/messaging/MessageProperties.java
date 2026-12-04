package com.example.shop.oracle.messaging;

import java.time.LocalDateTime;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * What a consumer reads of a message: the same {@code DBMS_AQ.MESSAGE_PROPERTIES_T} as {@link MessageOptions}, seen
 * from the side that reads it. The fields it does not map are skipped when it is read. A PL/SQL RECORD is never
 * {@code NULL}: one the routine did not set comes back with every field {@code null}.
 *
 * @param correlation what the publisher set, in {@link MessageOptions}
 * @param attempts    how many times it was dequeued before, by a transaction that rolled back
 * @param enqueueTime when it was enqueued, in UTC
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html#GUID-7232160F-22CF-4DF7-BAAF-96EDCC5CB452">
 *      MESSAGE_PROPERTIES_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlIgnoreAttributes({ "PRIORITY", "DELAY", "EXPIRATION", "RECIPIENT_LIST", "EXCEPTION_QUEUE", "STATE", "SENDER_ID",
		"ORIGINAL_MSGID", "SIGNATURE", "TRANSACTION_GROUP", "USER_PROPERTY", "DELIVERY_MODE", "SHARDID" })
public record MessageProperties(String correlation, Integer attempts, LocalDateTime enqueueTime) {
}
