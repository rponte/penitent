package com.example.shop.composites;

/**
 * {@code CUSTOMERS_PKG.CONTACT_REC}, a RECORD of the package whose {@code CUSTOMER_ID} PL/SQL declares
 * {@code NOT NULL}: Penitent reads that from the dictionary, and refuses a {@code null} there before the call.
 */
public record CustomerContact(Long customerId, String email) {
}
