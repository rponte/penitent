package com.example.shop.converters;

import io.github.rponte.penitent.convert.PlsqlConverter;

/**
 * A {@link Sku} as its text, a converter written as a class: {@code J}, the type the interfaces declare, and {@code D},
 * a type Penitent already carries to the routine's {@code VARCHAR2}. Both methods receive {@code null} for SQL
 * {@code NULL}, and keep it.
 */
public class SkuConverter implements PlsqlConverter<Sku, String> {

	@Override
	public String toDatabase(Sku sku) {
		return sku == null ? null : sku.value();
	}

	@Override
	public Sku fromDatabase(String value) {
		return value == null ? null : new Sku(value);
	}
}
