package com.example.shop.coordination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;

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
 * option records, on the same {@code ORDER_EVENTS} queue {@link OrderEvents} wraps, the payload a {@code Map} that
 * picks the {@code JSON} version of each. Not {@code @Transactional}: the point is the commit. Each test leaves the
 * queue empty.
 */
@DemoTest
@DisplayName("DBMS_AQ called directly: ENQUEUE and DEQUEUE with Oracle's own option records")
class DbmsAqTest {

	static final Map<String, Object> PAID = Map.of("type", "ORDER_PAID", "orderId", new BigDecimal("81"));

	@Autowired DbmsAq aq;
	@Autowired TransactionTemplate transaction;

	@AfterEach
	void an_empty_queue() {
		try {
			while (true) {
				transaction.executeWithoutResult(status -> aq.dequeue("ORDER_EVENTS",
						DequeueOptions.next(DbmsAq.NO_WAIT), new PlsqlOut<>(), new PlsqlOut<>(), new PlsqlOut<>()));
			}
		} catch (PlsqlExecutionException e) {
			assertThat(e.getCode()).as("ORA-25228, nothing left").isEqualTo(25228);
		}
	}

	@Test
	@DisplayName("a JSON document enqueued and committed is dequeued as sent, with the same message id and properties")
	void enqueued_and_dequeued() {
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
	@DisplayName("a dequeue that finds nothing is ORA-25228, where ORDER_EVENTS_PKG says empty")
	void nothing_to_dequeue() {
		// act, assert
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> aq.dequeue("ORDER_EVENTS",
				DequeueOptions.next(DbmsAq.NO_WAIT), new PlsqlOut<>(), new PlsqlOut<>(), new PlsqlOut<>())))
				.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(25228));
	}
}
