package com.example.shop.json;

import io.github.rponte.penitent.convert.PlsqlConverter;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link ProductSpec} as JSON text, with the application's JSON library, Jackson, as the Types page of Penitent's
 * documentation shows: Penitent needs no JSON library, and carries the text to and from the {@code JSON} type.
 */
public class ProductSpecJson implements PlsqlConverter<ProductSpec, String> {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Override
	public String toDatabase(ProductSpec spec) {
		return spec == null ? null : JSON.writeValueAsString(spec);
	}

	@Override
	public ProductSpec fromDatabase(String json) {
		return json == null ? null : JSON.readValue(json, ProductSpec.class);
	}
}
