package com.example.shop.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 10, transactions: {@link Checkout}, with Spring's {@code @Transactional}, and {@link ExplicitCheckout}, with
 * {@code PlsqlTransactions}, write an order with plain SQL and two routines, committed or rolled back together.
 *
 * <p>Unlike the other examples' tests, this one is not {@code @Transactional}: a transaction of the test's around the
 * call would hide the commit and the rollback it shows. What each test commits, it deletes at its end.
 */
@DemoTest
@DisplayName("Transactions: routines and plain SQL committed and rolled back together, with Spring or PlsqlTransactions")
class CheckoutTest {

	@Autowired Checkout checkout;
	@Autowired ExplicitCheckout explicitCheckout;
	@Autowired JdbcTemplate jdbc;
	@Autowired TransactionTemplate transaction;
	@Autowired PlsqlTransactions transactions;

	long customer;
	long mouse;

	@BeforeEach
	void a_customer_and_a_product_with_5_in_stock() {
		jdbc.update("INSERT INTO customers (name) VALUES ('Bia Transactions')");
		customer = jdbc.queryForObject("SELECT id FROM customers WHERE name = 'Bia Transactions'", Long.class);
		jdbc.update("INSERT INTO products (sku, name, price, stock) VALUES ('MOUSE-101', 'Mouse', 49.90, 5)");
		mouse = jdbc.queryForObject("SELECT id FROM products WHERE sku = 'MOUSE-101'", Long.class);
	}

	@AfterEach
	void delete_what_was_committed() {
		jdbc.update("DELETE FROM order_items WHERE order_id IN (SELECT id FROM orders WHERE customer_id = ?)", customer);
		jdbc.update("DELETE FROM orders WHERE customer_id = ?", customer);
		jdbc.update("DELETE FROM products WHERE id = ?", mouse);
		jdbc.update("DELETE FROM customers WHERE id = ?", customer);
	}

	@Test
	@DisplayName("one routine, outside a transaction: committed as the call ends by the pool's auto-commit")
	void one_routine_on_its_own() {
		// act
		checkout.restock(mouse, 3);

		// assert
		assertThat(stockOf(mouse)).isEqualTo(8);
	}

	@Test
	@DisplayName("@Transactional: plain SQL and two routines, committed together when the method returns")
	void spring_commits_everything() {
		// act
		long order = checkout.checkout(customer, mouse, 2);

		// assert
		assertThat(ordersOfTheCustomer()).isEqualTo(1);
		assertThat(itemsOf(order)).isEqualTo(1);
		assertThat(stockOf(mouse)).isEqualTo(3);
	}

	@Test
	@DisplayName("@Transactional: the second routine fails, and the order and its item, written before it, are rolled"
			+ " back with it")
	void spring_rolls_everything_back() {
		// act, assert
		assertThatThrownBy(() -> checkout.checkout(customer, mouse, 6))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
						e -> assertThat(e.getCode()).isEqualTo(20010));

		// assert
		assertThat(ordersOfTheCustomer()).isZero();
		assertThat(stockOf(mouse)).isEqualTo(5);
	}

	@Test
	@DisplayName("PlsqlTransactions: the same work in a block, committed when it returns")
	void a_block_commits_everything() throws Exception {
		// act
		long order = explicitCheckout.checkout(customer, mouse, 2);

		// assert
		assertThat(ordersOfTheCustomer()).isEqualTo(1);
		assertThat(itemsOf(order)).isEqualTo(1);
		assertThat(stockOf(mouse)).isEqualTo(3);
	}

	@Test
	@DisplayName("PlsqlTransactions: the second routine fails, the block is rolled back, and its exception comes out"
			+ " as it was thrown")
	void a_block_rolls_everything_back() {
		// act, assert
		assertThatThrownBy(() -> explicitCheckout.checkout(customer, mouse, 6))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
						e -> assertThat(e.getCode()).isEqualTo(20010));

		// assert
		assertThat(ordersOfTheCustomer()).isZero();
		assertThat(stockOf(mouse)).isEqualTo(5);
	}

	@Test
	@DisplayName("PlsqlTransactions: a commit that fails arrives as Spring's DataAccessException, as from the"
			+ " interfaces, and the block is rolled back")
	void a_block_whose_commit_fails() {
		// arrange: the failure has to be the block's own, at the commit. The bean's translator handles only that, and a
		// connection that cannot be obtained; a routine's error, as reserve's ORA-20010, is translated by the interface
		// that raised it, Stock, and is a PlsqlRoutineRaisedException with either translator, so it would pass with a
		// bean of the wrong translator too, as a_block_rolls_everything_back does. A constraint DEFERRABLE INITIALLY
		// DEFERRED is checked only at the commit, which it fails with ORA-02091. The table is the test's alone, not the
		// shop's, so it is created here and dropped at the end, rather than in a migration.
		jdbc.execute("CREATE TABLE checked_at_commit (quantity NUMBER"
				+ " CONSTRAINT positive_at_commit CHECK (quantity > 0) DEFERRABLE INITIALLY DEFERRED)");
		try {
			// act, assert
			assertThatThrownBy(() -> transactions.run(tx -> {
				try (Statement insert = tx.connection().createStatement()) {
					insert.executeUpdate("INSERT INTO checked_at_commit (quantity) VALUES (-1)");
				}
			}))
					.isInstanceOf(DataAccessException.class)
					.hasStackTraceContaining("ORA-02091");

			// assert
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM checked_at_commit", Integer.class)).isZero();
		} finally {
			jdbc.execute("DROP TABLE checked_at_commit PURGE");
		}
	}

	@Test
	@DisplayName("a PlsqlTransactions block inside a Spring transaction is refused before it runs, as the two would"
			+ " commit apart")
	void a_block_inside_a_spring_transaction() {
		// act, assert
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			try {
				explicitCheckout.checkout(customer, mouse, 2);
			} catch (SQLException e) {
				throw new IllegalStateException(e);
			}
		}))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("a Spring transaction is active on this thread, and a PlsqlTransaction would"
						+ " commit apart from it");

		// assert
		assertThat(ordersOfTheCustomer()).isZero();
		assertThat(stockOf(mouse)).isEqualTo(5);
	}

	private int stockOf(long product) {
		return jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, product);
	}

	private int ordersOfTheCustomer() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE customer_id = ?", Integer.class, customer);
	}

	private int itemsOf(long order) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE order_id = ?", Integer.class, order);
	}
}
