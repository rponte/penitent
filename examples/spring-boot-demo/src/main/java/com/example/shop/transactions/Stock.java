package com.example.shop.transactions;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code STOCK_PKG}, of {@code R__stock_pkg.sql}: routines that write, and never commit nor roll back. Penitent does
 * neither either: a call runs in the transaction of the connection it gets, Spring's inside a {@code @Transactional}
 * method, a {@code PlsqlTransactions} block's through {@code tx.using}, or, outside both, the pool's auto-commit,
 * which commits the call as it ends.
 */
@PlsqlPackage("STOCK_PKG")
public interface Stock {

	/** Puts units back in stock. */
	void restock(long productId, int quantity);

	/** Takes units out of stock; {@code ORA-20010} when there are not enough, and nothing changes. */
	void reserve(long productId, int quantity);

	/** Adds the product to the order, at its current price. */
	void addItem(long orderId, long productId, int quantity);
}
