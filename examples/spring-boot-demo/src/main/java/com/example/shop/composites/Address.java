package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlAttr;

/**
 * {@code ADDRESS_T}, an OBJECT type of the schema. Penitent matches its attributes by name, never by position:
 * {@code street} is {@code STREET}, and {@code postalCode}, which the type calls {@code ZIP}, says so with
 * {@code @PlsqlAttr}. Nothing here names the type: the dictionary says which type each parameter has.
 */
public record Address(String street, String city, @PlsqlAttr("ZIP") String postalCode) {
}
