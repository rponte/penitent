package com.example.shop.standalone;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlSchema;

/**
 * Routines that live directly in the schema, outside any package: {@code ORDER_TOTAL}, {@code PRICE_WITH_TAX} and
 * {@code REPRICE_ALL}, each of its own {@code R__} file. A Java method cannot live outside a type, so the interface
 * stands for the schema, with {@code @PlsqlSchema}: the session's, {@code SHOP}. Everything else works as for a package.
 */
@PlsqlSchema
public interface Pricing {

	/** A stand-alone function: the order's items at their prices, 0 for an order without items. */
	BigDecimal orderTotal(long orderId);

	/** A function whose rate has a {@code DEFAULT}: this method leaves it out, so the database uses its 10%. */
	BigDecimal priceWithTax(BigDecimal price);

	/** The same function with the rate given. */
	BigDecimal priceWithTax(BigDecimal price, BigDecimal rate);

	/** A stand-alone procedure that writes, and tells through an {@code OUT} how many products it changed. */
	void repriceAll(BigDecimal percent, PlsqlOut<Integer> updated);
}
