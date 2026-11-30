package com.example.shop.composites;

/** {@code CUSTOMER_CARD_T}, an OBJECT with an OBJECT inside it, its {@code ADDRESS_T}, which may be {@code null}. */
public record CustomerCard(Long customerId, String name, Address address) {
}
