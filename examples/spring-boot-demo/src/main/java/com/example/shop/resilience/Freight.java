package com.example.shop.resilience;

import java.math.BigDecimal;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code FREIGHT_PKG}, of {@code R__freight_pkg.sql}, with Resilience4j's circuit breaker, {@code carriers} in
 * {@code application.yaml}: when the quotes get slow, or the database fails, the circuit opens, and the next calls
 * fail at once with a {@code CallNotPermittedException}, without taking a connection, until the circuit tries again.
 */
@PlsqlPackage("FREIGHT_PKG")
public interface Freight {

	/**
	 * The freight to the destination, waiting on the carrier. A destination the carrier does not serve,
	 * {@code ORA-20211}, is the routine's answer, not a failure: the circuit does not count it.
	 */
	@CircuitBreaker(name = "carriers")
	BigDecimal quote(String destination);
}
