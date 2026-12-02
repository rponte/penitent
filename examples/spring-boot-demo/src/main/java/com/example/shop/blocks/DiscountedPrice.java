package com.example.shop.blocks;

import java.math.BigDecimal;

/** A row of the cursor {@code Discounts.pricesWith} opens, matched by column name: {@code SKU}, {@code PRICE}, {@code DISCOUNTED}. */
public record DiscountedPrice(String sku, BigDecimal price, BigDecimal discounted) {
}
