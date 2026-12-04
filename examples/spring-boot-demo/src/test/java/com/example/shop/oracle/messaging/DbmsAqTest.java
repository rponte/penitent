package com.example.shop.oracle.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlExecutionException;

import com.example.shop.DemoTest;

/**
 * Example 8, {@code DBMS_AQ} called directly: {@link DbmsAq} maps {@code ENQUEUE} and {@code DEQUEUE} with Oracle's own
 * option records, on the same {@code ORDER_EVENTS} queue {@link com.example.shop.messaging.OrderEvents} wraps, the
 * payload a {@code Map} that picks the {@code JSON} version of each; and its {@code default} methods, the common use,
 * which fill the records in.
 * {@link DbmsAq} is {@code @Transactional}, so each call commits by itself; the tests that roll back open the
 * transaction the call takes part in, with a {@code TransactionTemplate}. Not {@code @Transactional} itself: the
 * point is the commit. Each test leaves the queue empty.
 */
@DemoTest
@DisplayName("DBMS_AQ called directly: ENQUEUE and DEQUEUE, through default methods and with Oracle's option records")
class DbmsAqTest {

	static final Map<String, Object> PAID = Map.of("type", "ORDER_PAID", "orderId", new BigDecimal("81"));

	@Autowired DbmsAq aq;

	@AfterEach
	void an_empty_queue() {
		while (aq.dequeue("ORDER_EVENTS", DbmsAq.NO_WAIT).isPresent()) {
			// drained
		}
	}

	@Test
	@DisplayName("the common use, through default methods: a payload enqueued, and dequeued with its properties")
	void enqueued_and_dequeued() {
		// arrange
		byte[] id = aq.enqueue("ORDER_EVENTS", PAID, MessageOptions.correlated("order-81"));
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		Optional<Map<String, Object>> payload = aq.dequeue("ORDER_EVENTS", 1, properties);

		// assert
		assertThat(id).hasSize(16);
		assertThat(payload).contains(PAID);
		assertThat(properties.get().correlation()).isEqualTo("order-81");
	}

	@Test
	@DisplayName("the common use: a dequeue that finds nothing is an empty Optional")
	void nothing_to_dequeue() {
		// act
		Optional<Map<String, Object>> payload = aq.dequeue("ORDER_EVENTS", 0);

		// assert
		assertThat(payload).isEmpty();
	}

	@Test
	@DisplayName("a payload enqueued in a transaction rolled back is never seen")
	void enqueued_and_rolled_back(@Autowired TransactionTemplate transaction) {
		// arrange
		transaction.executeWithoutResult(status -> {
			aq.enqueue("ORDER_EVENTS", PAID);
			status.setRollbackOnly();
		});

		// act
		Optional<Map<String, Object>> payload = aq.dequeue("ORDER_EVENTS", 1);

		// assert
		assertThat(payload).isEmpty();
	}

	@Test
	@DisplayName("a payload dequeued and rolled back goes back to the queue, and comes again, one attempt on")
	void dequeued_and_rolled_back(@Autowired TransactionTemplate transaction) {
		// arrange
		aq.enqueue("ORDER_EVENTS", PAID);
		Optional<Map<String, Object>> first = transaction.execute(status -> {
			Optional<Map<String, Object>> payload = aq.dequeue("ORDER_EVENTS", 1);
			status.setRollbackOnly();
			return payload;
		});
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();

		// act
		Optional<Map<String, Object>> again = aq.dequeue("ORDER_EVENTS", 1, properties);

		// assert
		assertThat(first).contains(PAID);
		assertThat(again).contains(PAID);
		assertThat(properties.get().attempts()).isEqualTo(1);
	}

	@Test
	@DisplayName("ENQUEUE and DEQUEUE themselves, with Oracle's option records: the same message id both ways")
	void enqueued_and_dequeued_with_the_records() {
		// arrange
		PlsqlOut<byte[]> enqueued = new PlsqlOut<>();
		aq.enqueue("ORDER_EVENTS", EnqueueOptions.onCommit(), MessageOptions.correlated("order-81"), PAID, enqueued);
		PlsqlOut<MessageProperties> properties = new PlsqlOut<>();
		PlsqlOut<Map<String, Object>> payload = new PlsqlOut<>();
		PlsqlOut<byte[]> dequeued = new PlsqlOut<>();

		// act
		aq.dequeue("ORDER_EVENTS", DequeueOptions.next(1), properties, payload, dequeued);

		// assert
		assertThat(payload.get()).isEqualTo(PAID);
		assertThat(dequeued.get()).hasSize(16).isEqualTo(enqueued.get());
		assertThat(properties.get().correlation()).isEqualTo("order-81");
	}

	@Test
	@DisplayName("DEQUEUE itself, finding nothing: Oracle's ORA-25228, which the default method turns into empty")
	void nothing_to_dequeue_with_the_records() {
		// act, assert
		assertThatThrownBy(() -> aq.dequeue("ORDER_EVENTS", DequeueOptions.next(DbmsAq.NO_WAIT), new PlsqlOut<>(),
				new PlsqlOut<>(), new PlsqlOut<>()))
				.isInstanceOfSatisfying(PlsqlExecutionException.class,
						e -> assertThat(e.getCode()).isEqualTo(DbmsAq.NO_MESSAGE));
	}
}
