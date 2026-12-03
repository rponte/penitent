package com.example.shop.resilience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.DemoTest;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 13, Resilience4j's retry: {@link Warehouse}'s {@code @Retry} tries {@code WAREHOUSE_PKG.RESERVE} again while
 * another transaction holds the product, which the tests hold on a connection of their own, and not when the
 * routine refused it. The retry's metrics count the attempts.
 *
 * <p>Not {@code @Transactional}, as each attempt runs in the pool's auto-commit; what each test commits, it deletes at
 * its end.
 */
@DemoTest
@DisplayName("Resilience4j's retry: a lock another transaction holds is tried again, the routine's errors are not")
class WarehouseTest {

	@Autowired Warehouse warehouse;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;
	@Autowired RetryRegistry retries;

	/** Another transaction, holding the product's row. */
	Connection other;
	Retry.Metrics metrics;

	@BeforeEach
	void a_product_with_5_in_stock() {
		jdbc.update("INSERT INTO products (sku, name, price, stock) VALUES ('MOUSE-131', 'Mouse', 49.90, 5)");
		metrics = retries.retry("warehouse").getMetrics();
	}

	@AfterEach
	void release_and_delete() throws SQLException {
		if (other != null) {
			other.rollback();
			other.close();
		}
		jdbc.update("DELETE FROM products WHERE sku = 'MOUSE-131'");
	}

	@Test
	@DisplayName("a lock released after the first attempt: the second takes the stock")
	void released_before_the_second_attempt() throws SQLException {
		// arrange: the other transaction ends 200 ms in, before the retry's 500 ms wait is over
		holdTheProduct();
		long before = metrics.getNumberOfSuccessfulCallsWithRetryAttempt();
		CompletableFuture<Void> release = CompletableFuture.runAsync(this::rollbackTheOther,
				CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS));

		// act
		warehouse.reserve("MOUSE-131", 2);

		// assert
		release.join();
		assertThat(stockOf("MOUSE-131")).isEqualTo(3);
		assertThat(metrics.getNumberOfSuccessfulCallsWithRetryAttempt()).isEqualTo(before + 1);
	}

	@Test
	@DisplayName("a lock held through every attempt: the last attempt's exception, and nothing taken")
	void held_through_every_attempt() throws SQLException {
		// arrange
		holdTheProduct();
		long before = metrics.getNumberOfFailedCallsWithRetryAttempt();

		// act, assert: three attempts, 500 ms apart, as application.yaml says; ORA-00054, a transient failure
		assertThatThrownBy(() -> warehouse.reserve("MOUSE-131", 2))
				.isInstanceOf(PessimisticLockingFailureException.class)
				.isInstanceOf(TransientDataAccessException.class)
				.hasMessageContaining("ORA-00054");
		assertThat(metrics.getNumberOfFailedCallsWithRetryAttempt()).isEqualTo(before + 1);
		rollbackTheOther();
		assertThat(stockOf("MOUSE-131")).isEqualTo(5);
	}

	@Test
	@DisplayName("what the routine refused is not tried again: a product that does not exist, a short stock")
	void the_routines_errors() {
		// arrange
		long before = metrics.getNumberOfFailedCallsWithoutRetryAttempt();

		// act, assert
		assertThatThrownBy(() -> warehouse.reserve("NOPE-131", 1))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20201));
		assertThatThrownBy(() -> warehouse.reserve("MOUSE-131", 9))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20202));
		assertThat(metrics.getNumberOfFailedCallsWithoutRetryAttempt()).isEqualTo(before + 2);
	}

	/** Locks the product's row in a transaction of another connection, which stays open until the test ends it. */
	private void holdTheProduct() throws SQLException {
		other = dataSource.getConnection();
		other.setAutoCommit(false);
		try (Statement statement = other.createStatement()) {
			statement.execute("SELECT stock FROM products WHERE sku = 'MOUSE-131' FOR UPDATE");
		}
	}

	private void rollbackTheOther() {
		try {
			other.rollback();
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private int stockOf(String sku) {
		return jdbc.queryForObject("SELECT stock FROM products WHERE sku = ?", Integer.class, sku);
	}
}
