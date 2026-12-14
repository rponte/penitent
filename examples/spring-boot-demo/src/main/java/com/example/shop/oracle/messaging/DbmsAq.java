package com.example.shop.oracle.messaging;

import java.util.Map;
import java.util.Optional;

import org.springframework.transaction.annotation.Transactional;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlExecutionException;

/**
 * {@code DBMS_AQ} called directly, without a package of the schema around it: {@code ENQUEUE} and {@code DEQUEUE}, with
 * Oracle's own option records, {@link EnqueueOptions}, {@link DequeueOptions}, and the message's properties, the
 * payload a {@code Map} for a queue of {@code JSON}. Each has versions for a payload of {@code JSON}, {@code RAW}, an
 * OBJECT type and {@code XMLTYPE}: the {@code Map} picks the first, as Penitent sends a {@code JSON} and not an
 * {@code XMLTYPE}. The package's constants, which only PL/SQL reads, are here as Oracle documents them. A dequeue that
 * waits and finds nothing is Oracle's {@code ORA-25228}. The {@code default} methods are the common use: a payload
 * enqueued or dequeued with the options filled in, the id handed back, and no message an empty {@code Optional}.
 * {@code @Transactional}, as {@link com.example.shop.messaging.OrderEvents}: each call takes part in the caller's
 * transaction, or opens one of its own, so it does not rely on the pool's auto-commit.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_AQ.html">
 *      DBMS_AQ, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@Transactional
@PlsqlPackage("DBMS_AQ")
public interface DbmsAq {

	/** {@code DBMS_AQ.IMMEDIATE}: the operation is a transaction of its own. */
	int IMMEDIATE = 1;

	/** {@code DBMS_AQ.ON_COMMIT}: the operation is the caller's transaction's. */
	int ON_COMMIT = 2;

	/** {@code DBMS_AQ.PERSISTENT}: a message kept on disk. */
	int PERSISTENT = 1;

	/** {@code DBMS_AQ.NO_DELAY}: a message a consumer may see at once. */
	int NO_DELAY = 0;

	/** {@code DBMS_AQ.NEVER}: a message that waits for a consumer forever. */
	int NEVER = -1;

	/** {@code DBMS_AQ.REMOVE}: a message dequeued is taken off the queue. */
	int REMOVE = 3;

	/** {@code DBMS_AQ.NEXT_MESSAGE}: the message after the last one dequeued. */
	int NEXT_MESSAGE = 3;

	/** {@code DBMS_AQ.NO_WAIT}: a dequeue that does not wait. */
	int NO_WAIT = 0;

	/** {@code ORA-25228}: a dequeue that found no message in the time it waited. */
	int NO_MESSAGE = 25228;

	/** Enqueues {@code payload} on {@code queueName}; the message's id in {@code msgid}. */
	void enqueue(String queueName, EnqueueOptions enqueueOptions, MessageOptions messageProperties,
			Map<String, Object> payload, PlsqlOut<byte[]> msgid);

	/** Dequeues a message from {@code queueName}: its properties, its payload and its id. */
	void dequeue(String queueName, DequeueOptions dequeueOptions, PlsqlOut<MessageProperties> messageProperties,
			PlsqlOut<Map<String, Object>> payload, PlsqlOut<byte[]> msgid);

	/** Enqueues {@code payload} in the caller's transaction, with the queue's properties; the message's id. */
	default byte[] enqueue(String queueName, Map<String, Object> payload) {
		return enqueue(queueName, payload, MessageOptions.none());
	}

	/** The same, with the delay, expiration and correlation {@code properties} has. */
	default byte[] enqueue(String queueName, Map<String, Object> payload, MessageOptions properties) {
		PlsqlOut<byte[]> msgid = new PlsqlOut<>();
		enqueue(queueName, EnqueueOptions.onCommit(), properties, payload, msgid);
		return msgid.get();
	}

	/**
	 * Dequeues the next message's payload in the caller's transaction, waiting up to {@code waitSeconds} for one;
	 * empty when none came, Oracle's {@code ORA-25228}.
	 */
	default Optional<Map<String, Object>> dequeue(String queueName, int waitSeconds) {
		return dequeue(queueName, waitSeconds, new PlsqlOut<>());
	}

	/** The same, with the message's properties read into {@code properties}, left unset when none came. */
	default Optional<Map<String, Object>> dequeue(String queueName, int waitSeconds,
			PlsqlOut<MessageProperties> properties) {
		PlsqlOut<Map<String, Object>> payload = new PlsqlOut<>();
		try {
			dequeue(queueName, DequeueOptions.next(waitSeconds), properties, payload, new PlsqlOut<>());
			return Optional.of(payload.get());
		} catch (PlsqlExecutionException e) {
			if (e.getCode() == NO_MESSAGE) {
				return Optional.empty();
			}
			throw e;
		}
	}
}
