package com.example.shop.resilience;

import io.github.resilience4j.retry.annotation.Retry;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code WAREHOUSE_PKG}, of {@code R__warehouse_pkg.sql}, with Resilience4j's retry, {@code warehouse} in
 * {@code application.yaml}: the interface is a Spring bean, so the annotation works on its method as on any bean's.
 * A product another transaction holds is tried again, a few times, apart; what the routine refused is not, as the same
 * answer would come back.
 */
@PlsqlPackage("WAREHOUSE_PKG")
public interface Warehouse {

	/**
	 * Takes units out of stock, without waiting for a product another transaction holds: {@code ORA-00054}, which
	 * Spring's translator makes a {@code PessimisticLockingFailureException}, a {@code TransientDataAccessException},
	 * tried again. A product that does not exist, {@code ORA-20201}, and a short stock, {@code ORA-20202}, are the
	 * routine's errors, {@code PlsqlRoutineRaisedException}, not tried again.
	 *
	 * <p>Called outside a transaction, each attempt runs on a connection of its own, in auto-commit, as HikariCP, Spring
	 * Boot's pool, hands its connections out by default ({@code autoCommit}, default {@code true}, in
	 * <a href="https://github.com/brettwooldridge/HikariCP#frequently-used">its configuration</a>), so what an attempt
	 * did is committed as it ends: Penitent itself never commits. Inside a {@code @Transactional} method, the retry
	 * belongs on that method instead, so that each attempt is a new transaction.
	 */
	@Retry(name = "warehouse")
	void reserve(String sku, int quantity);
}
