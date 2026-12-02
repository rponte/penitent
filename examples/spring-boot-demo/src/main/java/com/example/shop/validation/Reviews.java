package com.example.shop.validation;

import java.math.BigDecimal;

import org.springframework.validation.annotation.Validated;

import io.github.rponte.penitent.PlsqlPackage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * {@code REVIEWS_PKG}, of {@code R__reviews_pkg.sql}, with Bean Validation: the interface is a Spring bean, so
 * {@code @Validated} makes Spring check its constraints around each call, as for any bean, with
 * {@code spring-boot-starter-validation}. Nothing here is Penitent's: an invalid argument is refused by Spring with a
 * {@code ConstraintViolationException}, before the call takes a connection.
 */
@PlsqlPackage("REVIEWS_PKG")
@Validated
public interface Reviews {

	/** {@code @Valid} checks the record's own constraints, its components'. */
	long addReview(@NotNull @Valid Review review);

	/**
	 * A constraint on the return value, checked after the call, on what the database sent back: the routine has run.
	 * {@code NULL}, for a product without reviews, is refused: this method is for a product that has some.
	 */
	@NotNull
	BigDecimal averageRating(@Positive long productId);

	/** A blank author would match no review, or a review without an author: refused before the call. */
	int removeReviewsBy(@NotBlank String author);
}
