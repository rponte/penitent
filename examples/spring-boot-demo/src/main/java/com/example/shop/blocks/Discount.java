package com.example.shop.blocks;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlType;

/**
 * {@code DISCOUNT_T}, an OBJECT type with a member method. A block has no signature in the dictionary to say which
 * Oracle type a parameter is, so the class says it, with {@code @PlsqlType}, once for every block that sends it. Its
 * attributes are matched by name, as for a routine: {@code percentOff} is {@code PERCENT_OFF}.
 *
 * @param maxAmount the most it takes off a price, or {@code null} for no limit
 */
@PlsqlType("DISCOUNT_T")
public record Discount(BigDecimal percentOff, BigDecimal maxAmount) {
}
