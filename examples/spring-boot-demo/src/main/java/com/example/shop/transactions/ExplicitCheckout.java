package com.example.shop.transactions;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.springframework.stereotype.Service;

import io.github.rponte.penitent.PlsqlTransactions;

/**
 * The same checkout with {@code PlsqlTransactions}, the explicit way, as an application without Spring does it: a
 * block committed when it returns and rolled back when it throws. In a Spring application, Spring's transactions are
 * the way to go, as {@link Checkout} shows; a block still works there, outside any Spring transaction, and one
 * inside a Spring transaction is refused, as the two would commit apart.
 *
 * <p>Inside the block, an interface takes part through {@code tx.using}, and plain SQL through
 * {@code tx.connection()}: a {@code JdbcTemplate} would take a connection of its own, outside the block.
 */
@Service
public class ExplicitCheckout {

	private final PlsqlTransactions transactions;
	private final Stock stock;

	ExplicitCheckout(PlsqlTransactions transactions, Stock stock) {
		this.transactions = transactions;
		this.stock = stock;
	}

	/**
	 * Plain SQL and two routines in one block: rolled back on any exception, checked or not, which comes out as it was
	 * thrown, without a wrapper; so the {@code SQLException} of the plain SQL is declared, as it would be without the
	 * block.
	 */
	public long checkout(long customerId, long productId, int quantity) throws SQLException {
		return transactions.runWithResult(tx -> {
			Stock inBlock = tx.using(stock);

			long orderId;
			try (PreparedStatement insert = tx.connection().prepareStatement(OrderRepository.INSERT,
					new String[] { "ID" })) {
				insert.setLong(1, customerId);
				insert.executeUpdate();
				try (ResultSet key = insert.getGeneratedKeys()) {
					key.next();
					orderId = key.getLong(1);
				}
			}
			inBlock.addItem(orderId, productId, quantity);
			inBlock.reserve(productId, quantity);
			return orderId;
		});
	}
}
