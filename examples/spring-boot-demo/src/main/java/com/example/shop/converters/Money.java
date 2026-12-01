package com.example.shop.converters;

import java.math.BigDecimal;

/**
 * An amount of money, a value object of the domain that Oracle does not know: a {@code NUMBER} in the database, a
 * {@code Money} in Java, through the converter that {@link ConvertersConfiguration} registers for every interface.
 */
public record Money(BigDecimal amount) {
}
