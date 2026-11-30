package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;

/**
 * {@code CUSTOMERS%ROWTYPE}: one component per column of {@code customers}, by the column's name, a flag stored as
 * {@code 'S'} or {@code 'N'} included. A column added to the table is a field of the {@code %ROWTYPE} too, which this
 * record must then map, or ignore with {@code @PlsqlIgnoreAttributes}.
 */
public record Customer(Long id, String name, String email, String street, String city,
		@PlsqlAttr("ZIP") String postalCode, @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip,
		String notes) {
}
