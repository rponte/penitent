package com.example.shop.transactions;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The checkout with Spring's transactions, the way for a Spring application: the interfaces the starter registers
 * take part in a {@code @Transactional} method by themselves, with the {@code JdbcTemplate} work of
 * {@link OrderRepository}.
 */
@Service
public class Checkout {

	private final Stock stock;
	private final OrderRepository orders;

	Checkout(Stock stock, OrderRepository orders) {
		this.stock = stock;
		this.orders = orders;
	}

	/**
	 * One routine, without {@code @Transactional}: outside a transaction, the call runs on a connection in
	 * auto-commit, as HikariCP, Spring Boot's pool, hands its connections out by default ({@code autoCommit}, default
	 * {@code true}, in <a href="https://github.com/brettwooldridge/HikariCP#frequently-used">its configuration</a>), so
	 * it is committed as it ends, as a {@code JdbcTemplate} call would be. Penitent itself never commits.
	 */
	public void restock(long productId, int quantity) {
		stock.restock(productId, quantity);
	}

	/**
	 * Plain SQL and two routines in one transaction: committed together when the method returns, and rolled back
	 * together when an exception leaves it, as {@code reserve}'s {@code PlsqlRoutineRaisedException} when the stock is
	 * short. The order and its item, written before, go with it.
	 */
	@Transactional
	public long checkout(long customerId, long productId, int quantity) {
		long orderId = orders.create(customerId);
		stock.addItem(orderId, productId, quantity);
		stock.reserve(productId, quantity);
		return orderId;
	}
}
