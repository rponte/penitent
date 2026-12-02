package com.example.shop.validation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * {@code REVIEW_T}, an OBJECT type, matched by its attributes' names as any composite is. Its components carry Bean
 * Validation's constraints, which a parameter marked {@code @Valid} checks, before the call; Penitent itself ignores
 * them.
 */
public record Review(
		@NotNull @Positive Long productId,
		@NotNull @Min(1) @Max(5) Integer rating,
		@NotBlank @Size(max = 60) String author,
		@Size(max = 400) String body) {
}
