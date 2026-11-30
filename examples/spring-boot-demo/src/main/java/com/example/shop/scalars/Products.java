package com.example.shop.scalars;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code PRODUCTS_PKG}, of {@code V1_1__products_pkg.sql}: each method calls the routine of the same name in
 * SNAKE_CASE, and Penitent reads the Oracle types from the dictionary. The starter registers it as a bean, because it
 * is in the application's packages.
 */
@PlsqlPackage("PRODUCTS_PKG")
public interface Products {

	/** A NUMBER, a VARCHAR2 and a DATE in, the generated id out; a {@code null} launch date is stored as NULL. */
	void addProduct(String sku, String name, BigDecimal price, LocalDate launchedOn, PlsqlOut<Long> id);

	String nameOf(long id);

	BigDecimal priceOf(long id);

	/** Empty when the function returns NULL, before the product's launch. */
	Optional<LocalDate> launchedOn(long id);

	Optional<Integer> daysSinceLaunch(long id, LocalDate today);

	void reprice(long id, BigDecimal price, LocalDateTime at);

	LocalDateTime repricedAt(long id);

	/** An IN OUT: the quantity to add goes in, {@code null} adding nothing, and the stock after it comes back. */
	void restock(long id, PlsqlOut<Integer> quantity);

	/** A native BOOLEAN, as Oracle 23ai has it: no annotation needed. */
	void setFeatured(long id, boolean featured);

	boolean isFeatured(long id);

	/** A flag stored as 'S' or 'N', declared on the parameter. */
	void setActive(long id, @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean active);

	/** The same flag read back, declared on the method, for its return value. */
	@PlsqlBoolean(trueValue = "S", falseValue = "N")
	boolean activeFlag(long id);
}
