package com.example.shop.json;

import java.math.BigDecimal;
import java.util.List;

/**
 * A product's specification as the application's own class: {@link ProductSpecJson} writes it as the document's text
 * and reads it back, with Jackson, and Penitent carries the text to the {@code JSON} parameter.
 */
public record ProductSpec(String brand, BigDecimal weightKg, List<String> colors) {
}
