package com.example.shop.coordination;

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
	@DisplayName("an event dequeued in a transaction rolled back goes back to the queue, and is dequeued again")
	void consumed_and_rolled_back() {
		// arrange
		transaction.executeWithoutResult(status -> events.publish(PAID));
		Optional<Map<String, Object>> first = transaction.execute(status -> {
			Optional<Map<String, Object>> event = events.nextEvent(1);
			status.setRollbackOnly();
			return event;
		});

		// act
		Optional<Map<String, Object>> again = transaction.execute(status -> events.nextEvent(1));

		// assert
		assertThat(first).contains(PAID);
		assertThat(again).contains(PAID);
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
}
