package com.example.shop.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Example 12, Bean Validation: {@link Reviews} has {@code @Validated} and constraints on its parameters, on the
 * components of {@link Review}, and on a return value. The tests read each violation by its path and its constraint,
 * not by its message, which Hibernate Validator writes in the JVM's language. Each test creates what it needs, and its
 * transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Bean Validation: constraints on the parameters and a record's components refused before the call")
class ReviewsTest {

	@Autowired Reviews reviews;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	long mouse;

	@BeforeEach
	void a_product() {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES ('MOUSE-121', 'Mouse', 49.90)");
		mouse = jdbc.queryForObject("SELECT id FROM products WHERE sku = 'MOUSE-121'", Long.class);
	}

	@Test
	@DisplayName("a valid review reaches the routine")
	void a_valid_review() {
		// act
		long id = reviews.addReview(new Review(mouse, 5, "Ana", "Quiet clicks"));

		// assert
		assertThat(jdbc.queryForObject("SELECT rating FROM reviews WHERE id = ?", Integer.class, id)).isEqualTo(5);
	}

	@Test
	@DisplayName("@Valid on a record: each component that breaks its constraint, by its path, and nothing written")
	void a_records_components() {
		// arrange
		Review invalid = new Review(mouse, 9, " ", "x".repeat(401));

		// act, assert
		assertThatThrownBy(() -> reviews.addReview(invalid))
				.isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(violationsOf(e))
						.containsOnly(
								Map.entry("addReview.review.rating", Max.class),
								Map.entry("addReview.review.author", NotBlank.class),
								Map.entry("addReview.review.body", Size.class)));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE product_id = ?", Integer.class, mouse))
				.isZero();
	}

	@Test
	@DisplayName("constraints on plain parameters: a null record, an id that is not positive, a blank author")
	void plain_parameters() {
		// act, assert
		assertThatThrownBy(() -> reviews.addReview(null))
				.isInstanceOfSatisfying(ConstraintViolationException.class,
						e -> assertThat(violationsOf(e)).containsOnly(Map.entry("addReview.review", NotNull.class)));
		assertThatThrownBy(() -> reviews.averageRating(0))
				.isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(violationsOf(e))
						.containsOnly(Map.entry("averageRating.productId", Positive.class)));
		assertThatThrownBy(() -> reviews.removeReviewsBy(""))
				.isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(violationsOf(e))
						.containsOnly(Map.entry("removeReviewsBy.author", NotBlank.class)));
	}

	@Test
	@DisplayName("a constraint on the return value is checked after the call, on what the database sent back")
	void the_return_value() {
		// arrange
		reviews.addReview(new Review(mouse, 4, "Ana", null));
		reviews.addReview(new Review(mouse, 5, "Bia", null));
		jdbc.update("INSERT INTO products (sku, name, price) VALUES ('CABLE-121', 'Cable', 15.00)");
		long unreviewed = jdbc.queryForObject("SELECT id FROM products WHERE sku = 'CABLE-121'", Long.class);

		// act, assert
		assertThat(reviews.averageRating(mouse)).isEqualByComparingTo("4.5");
		assertThatThrownBy(() -> reviews.averageRating(unreviewed))
				.isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(violationsOf(e))
						.containsOnly(Map.entry("averageRating.<return value>", NotNull.class)));
	}

	@Test
	@DisplayName("without @Validated, the same review reaches the database, which refuses it as the routine's error")
	void without_validation() {
		// arrange
		Unvalidated unvalidated = SpringPlsqlPackages.create(Unvalidated.class, dataSource);

		// act, assert: ORA-02290, the table's CHECK on the rating
		assertThatThrownBy(() -> unvalidated.addReview(new Review(mouse, 9, "Ana", null)))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(2290));
	}

	/** Each violation's path, with its constraint's annotation. */
	private static Map<String, Class<?>> violationsOf(ConstraintViolationException e) {
		return e.getConstraintViolations().stream().collect(Collectors.toMap(v -> v.getPropertyPath().toString(),
				(ConstraintViolation<?> v) -> v.getConstraintDescriptor().getAnnotation().annotationType()));
	}

	/**
	 * The same package without {@code @Validated}: the record's constraints are inert. Nested, so that the starter
	 * does not register it.
	 */
	@PlsqlPackage("REVIEWS_PKG")
	interface Unvalidated {

		long addReview(Review review);
	}
}
