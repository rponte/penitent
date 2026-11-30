package com.example.shop.composites;

import java.util.List;

/**
 * {@code CUSTOMERS_PKG.CUSTOMER_SUMMARY_REC}, a RECORD of the package, which holds an OBJECT, {@code ADDRESS_T}, and a
 * collection of the package, {@code TAG_LIST_T}, as a {@code List}. Mapped as an OBJECT is: by the names of its fields.
 */
public record CustomerSummary(Long customerId, String name, Address address, List<String> tags) {
}
