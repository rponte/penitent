package com.example.shop.messaging;

import static org.assertj.core.api.Assertions.assertThat;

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

import com.example.shop.DemoTest;
import com.example.shop.oracle.messaging.DbmsAq;
import com.example.shop.oracle.messaging.MessageOptions;
import com.example.shop.oracle.messaging.MessageProperties;

/**
 * Example 8, Transactional Event Queues: {@link OrderEvents} publishes and reads {@link OrderEvent}s on
 * {@code ORDER_EVENTS}, and the queue holds them as plain JSON, which {@link DbmsAq} reads and writes here as any other
 * client would. Both are {@code @Transactional}, so each call commits by itself; the tests that roll back open the
 * transaction the call takes part in, with a {@code TransactionTemplate}. Not {@code @Transactional} itself: the point
 * is the commit. Each test leaves the queue empty.
 */
@DemoTest
@DisplayName("Transactional Event Queues: OrderEvents published and read in the caller's transaction, as JSON")
class OrderEventsTest {

	static final OrderEvent PAID = OrderEvent.paid(81);

	@Autowired OrderEvents events;
	@Autowired DbmsAq aq;

	@AfterEach
	void an_empty_queue() {
		while (events.nextEvent(0).isPresent()) {
			// drained
		}
	}

	@Test
	@DisplayName("an event published and committed is read as the event sent, with a message id")
	void published_and_consumed() {
		// arrange
		byte[] id = events.publish(PAID);

		// act
		Optional<OrderEvent> consumed = events.nextEvent(1);

		// assert
		assertThat(id).hasSize(16);
		assertThat(consumed).contains(PAID);
	}

	@Test
	@DisplayName("an event published in a transaction rolled back is never seen")
	void published_and_rolled_back(@Autowired TransactionTemplate transaction) {
		// arrange
		transaction.executeWithoutResult(status -> {
			events.publish(PAID);
			status.setRollbackOnly();
		});

		// act
		Optional<OrderEvent> consumed = events.nextEvent(1);

		// assert
		assertThat(consumed).isEmpty();
	}

	@Test
	@DisplayName("an event dequeued in a transaction rolled back goes back to the queue, and comes again, one attempt on")
	void consumed_and_rolled_back(@Autowired TransactionTemplate transaction) {
		// arrange
		events.publish(PAID);
		Optional<OrderEvent> first = transaction.execute(status -> {
			Optional<OrderEvent> event = events.nextEvent(1);
			status.setRollbackOnly();
			return event;
		});
		PlsqlOut<OrderEvent> again = new PlsqlOut<>();
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		boolean came = events.nextEvent(1, again, properties);

		// assert
		assertThat(first).contains(PAID);
		assertThat(came).isTrue();
		assertThat(again.get()).isEqualTo(PAID);
		assertThat(properties.get().attempts()).isEqualTo(1);
	}

	@Test
	@DisplayName("DBMS_AQ's own record: a correlation id the publisher sets, read back by the consumer with the rest")
	void options_and_properties() {
		// arrange
		events.publish(PAID, MessageOptions.correlated("order-81"));
		PlsqlOut<OrderEvent> consumed = new PlsqlOut<>();
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		events.nextEvent(1, consumed, properties);

		// assert
		assertThat(consumed.get()).isEqualTo(PAID);
		assertThat(properties.get().correlation()).isEqualTo("order-81");
		assertThat(properties.get().attempts()).isZero();
		assertThat(properties.get().enqueueTime()).as("the queue's, in UTC").isNotNull();
	}

	@Test
	@DisplayName("DBMS_AQ's own record: an event published with a delay is not seen before it")
	void a_delayed_event() {
		// arrange
		events.publish(PAID, MessageOptions.correlated("order-81").delayedBy(2));

		// act
		Optional<OrderEvent> right_away = events.nextEvent(0);
		Optional<OrderEvent> later = events.nextEvent(10);

		// assert
		assertThat(right_away).isEmpty();
		assertThat(later).contains(PAID);
	}

	@Test
	@DisplayName("no event: the properties come back with every field null, as a PL/SQL RECORD is never NULL")
	void no_event_no_properties() {
		// arrange
		PlsqlOut<OrderEvent> event = new PlsqlOut<>();
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		boolean came = events.nextEvent(0, event, properties);

		// assert
		assertThat(came).isFalse();
		assertThat(properties.get()).isEqualTo(new MessageProperties(null, null, null));
	}

	@Test
	@DisplayName("a consumer waiting for an event gets it when another transaction commits it")
	void a_consumer_that_waits() throws Exception {
		// arrange: the consumer waits up to 10 s, on a thread of its own
		CompletableFuture<Optional<OrderEvent>> waiting = CompletableFuture
				.supplyAsync(() -> events.nextEvent(10));
		Thread.sleep(500);

		// act
		events.publish(PAID);

		// assert
		assertThat(waiting.get(15, TimeUnit.SECONDS)).contains(PAID);
	}

	@Test
	@DisplayName("what the queue holds is plain JSON: an event published is read, through DBMS_AQ, as the document")
	void published_as_plain_json() {
		// arrange
		events.publish(PAID);

		// act
		Optional<Map<String, Object>> document = aq.dequeue("ORDER_EVENTS", 1);

		// assert
		assertThat(document).contains(Map.of("type", "ORDER_PAID", "orderId", new BigDecimal("81")));
	}

	@Test
	@DisplayName("a JSON document another producer enqueued, through DBMS_AQ, is read as an OrderEvent")
	void plain_json_consumed() {
		// arrange
		aq.enqueue("ORDER_EVENTS", Map.of("type", "ORDER_PAID", "orderId", 81));

		// act
		Optional<OrderEvent> consumed = events.nextEvent(1);

		// assert
		assertThat(consumed).contains(PAID);
	}
}
