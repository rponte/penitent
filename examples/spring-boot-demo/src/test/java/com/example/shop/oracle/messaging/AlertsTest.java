package com.example.shop.oracle.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;

/**
 * Example 8, {@code DBMS_ALERT}: one session waits for an alert, on a thread of its own, inside a transaction that
 * holds its connection; the test signals it from another, and commits or rolls back. Not {@code @Transactional}: the
 * point is the commit.
 */
@DemoTest
@DisplayName("DBMS_ALERT: an alert delivered to another session when the signal commits, and only then")
class AlertsTest {

	@Autowired DbmsAlert alerts;
	@Autowired TransactionTemplate transaction;

	@Test
	@DisplayName("a signal committed: the waiting session gets its message")
	void a_signal_committed() throws Exception {
		// arrange
		CountDownLatch registered = new CountDownLatch(1);
		CompletableFuture<Received> waiting = CompletableFuture.supplyAsync(() -> waitFor("ORDER_PAID", registered, 10));
		assertThat(registered.await(10, TimeUnit.SECONDS)).isTrue();

		// act
		transaction.executeWithoutResult(status -> alerts.signal("ORDER_PAID", "order 81"));

		// assert
		assertThat(waiting.get(15, TimeUnit.SECONDS)).isEqualTo(new Received("order 81", 0));
	}

	@Test
	@DisplayName("a signal rolled back: never delivered, and the wait times out")
	void a_signal_rolled_back() throws Exception {
		// arrange
		CountDownLatch registered = new CountDownLatch(1);
		CompletableFuture<Received> waiting = CompletableFuture.supplyAsync(() -> waitFor("ORDER_VOIDED", registered, 2));
		assertThat(registered.await(10, TimeUnit.SECONDS)).isTrue();

		// act
		transaction.executeWithoutResult(status -> {
			alerts.signal("ORDER_VOIDED", "order 82");
			status.setRollbackOnly();
		});

		// assert
		assertThat(waiting.get(15, TimeUnit.SECONDS)).isEqualTo(new Received(null, 1));
	}

	/** Registers, says so, and waits, all on one connection: a transaction's. */
	private Received waitFor(String name, CountDownLatch registered, int timeoutSeconds) {
		return transaction.execute(status -> {
			alerts.register(name);
			registered.countDown();
			PlsqlOut<String> message = new PlsqlOut<>();
			PlsqlOut<Integer> outcome = new PlsqlOut<>();
			alerts.waitone(name, message, outcome, timeoutSeconds);
			alerts.remove(name);
			return new Received(message.get(), outcome.get());
		});
	}

	record Received(String message, int status) {
	}
}
