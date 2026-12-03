package com.example.shop.resilience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.DemoTest;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 13, Resilience4j's circuit breaker: {@link Freight}'s {@code @CircuitBreaker} guards
 * {@code FREIGHT_PKG.QUOTE}, which waits as long as {@code CARRIER_LINK} says, set by each test.
 * {@code FREIGHT_QUOTES} counts the quotes that reached the database. Each test starts with the circuit closed.
 *
 * <p>Not {@code @Transactional}: the routine waits on a latency the test commits. What each test commits, it puts
 * back at its end.
 */
@DemoTest
@DisplayName("Resilience4j's circuit breaker: slow quotes open it, the routine's errors do not count")
class FreightTest {

	@Autowired Freight freight;
	@Autowired JdbcTemplate jdbc;
	@Autowired CircuitBreakerRegistry circuitBreakers;

	CircuitBreaker carriers;

	@BeforeEach
	void a_closed_circuit() {
		carriers = circuitBreakers.circuitBreaker("carriers");
		carriers.reset();
	}

	@AfterEach
	void a_fast_carrier_again() {
		carrierLatency(0);
		jdbc.update("DELETE FROM freight_quotes");
		carriers.reset();
	}

	@Test
	@DisplayName("fast quotes: answered, and the circuit stays closed")
	void fast_quotes() {
		// act
		freight.quote("NATAL");
		freight.quote("RECIFE");
		freight.quote("NATAL");

		// assert
		assertThat(carriers.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
		assertThat(quotesThatReachedTheDatabase()).isEqualTo(3);
	}

	@Test
	@DisplayName("slow quotes, though answered, open the circuit; the next call fails at once, without the database")
	void slow_quotes_open_the_circuit() {
		// arrange: 0.7 s, above the 500 ms application.yaml calls slow
		carrierLatency(0.7);

		// act: two calls, the minimum the circuit needs to judge, both slow
		assertThat(freight.quote("NATAL")).isEqualByComparingTo("25.90");
		assertThat(freight.quote("RECIFE")).isEqualByComparingTo("31.50");

		// assert
		assertThat(carriers.getState()).isEqualTo(CircuitBreaker.State.OPEN);
		long start = System.nanoTime();
		assertThatThrownBy(() -> freight.quote("NATAL")).isInstanceOf(CallNotPermittedException.class);
		assertThat((System.nanoTime() - start) / 1_000_000).as("ms the refused call took").isLessThan(500);
		assertThat(quotesThatReachedTheDatabase()).isEqualTo(2);
	}

	@Test
	@DisplayName("a destination the carrier does not serve is the routine's answer: it does not count as a failure")
	void the_routines_errors_do_not_count() {
		// act
		for (int i = 0; i < 4; i++) {
			assertThatThrownBy(() -> freight.quote("NOWHERE")).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20211));
		}

		// assert
		assertThat(carriers.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
		assertThat(carriers.getMetrics().getNumberOfFailedCalls()).isZero();
	}

	private void carrierLatency(double seconds) {
		jdbc.update("UPDATE carrier_link SET latency_seconds = ?", seconds);
	}

	private int quotesThatReachedTheDatabase() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM freight_quotes", Integer.class);
	}
}
