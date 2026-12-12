package com.example.shop.composites;

/**
 * {@code CUSTOMERS_PKG.CUSTOMER_PROFILE_REC}, a RECORD of the package with a field of a table's {@code %ROWTYPE},
 * {@code customers%ROWTYPE}: that field is read as the table's columns, into the record that maps the row,
 * {@link Customer}, as a {@code %ROWTYPE} returned on its own is.
 */
public record CustomerProfile(Customer customer, Long tagCount) {
}
