package com.example.shop.coordination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlExecutionException;

import com.example.shop.DemoTest;

/**
 * Example 8, Transactional Event Queues: {@link OrderEvents} enqueues and dequeues JSON events on {@code ORDER_EVENTS},
 * each in a transaction of Spring's, committed or rolled back. Not {@code @Transactional}: the point is the commit.
 * Each test leaves the queue empty.
 */
@DemoTest
@DisplayName("Transactional Event Queues: JSON events enqueued and dequeued in the caller's transaction")
class OrderEventsTest {

	static final Map<String, Object> PAID = Map.of("type", "ORDER_PAID", "order", new BigDecimal("81"));

	@Autowired OrderEvents events;
	@Autowired DbmsAq aq;
	@Autowired TransactionTemplate transaction;

	@AfterEach
	void an_empty_queue() {
		while (transaction.execute(status -> events.nextEvent(0)).isPresent()) {
			// drained
		}
	}

	@Test
	@DisplayName("an event published and committed is dequeued as the document sent, with a message id")
	void published_and_consumed() {
		// arrange
		byte[] id = transaction.execute(status -> events.publish(PAID));

		// act
		Optional<Map<String, Object>> consumed = transaction.execute(status -> events.nextEvent(1));

		// assert
		assertThat(id).hasSize(16);
		assertThat(consumed).contains(PAID);
	}

	@Test
	@DisplayName("an event published in a transaction rolled back is never seen")
	void published_and_rolled_back() {
		// arrange
		transaction.executeWithoutResult(status -> {
			events.publish(PAID);
			status.setRollbackOnly();
		});

		// act
		Optional<Map<String, Object>> consumed = transaction.execute(status -> events.nextEvent(1));

		// assert
		assertThat(consumed).isEmpty();
	}

	@Test
	@DisplayName("an event dequeued in a transaction rolled back goes back to the queue, and comes again, one attempt on")
	void consumed_and_rolled_back() {
		// arrange
		transaction.executeWithoutResult(status -> events.publish(PAID));
		Optional<Map<String, Object>> first = transaction.execute(status -> {
			Optional<Map<String, Object>> event = events.nextEvent(1);
			status.setRollbackOnly();
			return event;
		});
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		Optional<Map<String, Object>> again = transaction.execute(status -> events.nextEvent(1, properties));

		// assert
		assertThat(first).contains(PAID);
		assertThat(again).contains(PAID);
		assertThat(properties.get().attempts()).isEqualTo(1);
	}

	@Test
	@DisplayName("DBMS_AQ's own record: a correlation id the publisher sets, read back by the consumer with the rest")
	void options_and_properties() {
		// arrange
		transaction.executeWithoutResult(status -> events.publish(PAID, MessageOptions.correlated("order-81")));
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		Optional<Map<String, Object>> consumed = transaction.execute(status -> events.nextEvent(1, properties));

		// assert
		assertThat(consumed).contains(PAID);
		assertThat(properties.get().correlation()).isEqualTo("order-81");
		assertThat(properties.get().attempts()).isZero();
		assertThat(properties.get().enqueueTime()).as("the queue's, in UTC").isNotNull();
	}

	@Test
	@DisplayName("DBMS_AQ's own record: an event published with a delay is not seen before it")
	void a_delayed_event() {
		// arrange
		transaction.executeWithoutResult(
				status -> events.publish(PAID, MessageOptions.correlated("order-81").delayedBy(2)));

		// act
		Optional<Map<String, Object>> right_away = transaction.execute(status -> events.nextEvent(0));
		Optional<Map<String, Object>> later = transaction.execute(status -> events.nextEvent(10));

		// assert
		assertThat(right_away).isEmpty();
		assertThat(later).contains(PAID);
	}

	@Test
	@DisplayName("no event: the properties come back with every field null, as a PL/SQL RECORD is never NULL")
	void no_event_no_properties() {
		// arrange
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		Optional<Map<String, Object>> consumed = transaction.execute(status -> events.nextEvent(0, properties));

		// assert
		assertThat(consumed).isEmpty();
		assertThat(properties.get()).isEqualTo(new MessageProperties(null, null, null));
	}

	@Test
	@DisplayName("a consumer waiting for an event gets it when another transaction commits it")
	void a_consumer_that_waits() throws Exception {
		// arrange: the consumer waits up to 10 s, on a thread of its own
		CompletableFuture<Optional<Map<String, Object>>> waiting = CompletableFuture
				.supplyAsync(() -> transaction.execute(status -> events.nextEvent(10)));
		Thread.sleep(500);

		// act
		transaction.executeWithoutResult(status -> events.publish(PAID));

		// assert
		assertThat(waiting.get(15, TimeUnit.SECONDS)).contains(PAID);
	}

	@Test
	@DisplayName("DBMS_AQ called directly: ENQUEUE and DEQUEUE with Oracle's own option records, the payload a Map")
	void enqueued_and_dequeued_directly() {
		// arrange
		PlsqlOut<byte[]> enqueued = new PlsqlOut<>();
		transaction.executeWithoutResult(status -> aq.enqueue("ORDER_EVENTS", EnqueueOptions.onCommit(),
				MessageOptions.correlated("order-81"), PAID, enqueued));
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();
		PlsqlOut<Map<String, Object>> payload = new PlsqlOut<>();
		PlsqlOut<byte[]> dequeued = new PlsqlOut<>();

		// act
		transaction.executeWithoutResult(
				status -> aq.dequeue("ORDER_EVENTS", DequeueOptions.next(1), properties, payload, dequeued));

		// assert
		assertThat(payload.get()).isEqualTo(PAID);
		assertThat(dequeued.get()).hasSize(16).isEqualTo(enqueued.get());
		assertThat(properties.get().correlation()).isEqualTo("order-81");
	}

	@Test
	@DisplayName("DBMS_AQ called directly: a dequeue that finds nothing is ORA-25228, where the package says empty")
	void nothing_to_dequeue_directly() {
		// act, assert
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> aq.dequeue("ORDER_EVENTS",
				DequeueOptions.next(DbmsAq.NO_WAIT), new PlsqlOut<>(), new PlsqlOut<>(), new PlsqlOut<>())))
				.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(25228));
	}
}
