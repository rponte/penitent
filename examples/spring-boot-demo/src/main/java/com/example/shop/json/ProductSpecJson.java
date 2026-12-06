package com.example.shop.json;

import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.json.PlsqlJson;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link ProductSpec} as JSON text, with the application's JSON library, Jackson, as the Types page of Penitent's
 * documentation shows: Penitent needs no JSON library, and carries the document, a {@link PlsqlJson}, to and from the
 * {@code JSON} type. To a {@code PlsqlJson}, rather than a {@code String}, the converter says what the text is, and it
 * would bind as well to JSON kept in a {@code CLOB}, as on Oracle 19c.
 */
public class ProductSpecJson implements PlsqlConverter<ProductSpec, PlsqlJson> {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Override
	public PlsqlJson toDatabase(ProductSpec spec) {
		return spec == null ? null : PlsqlJson.of(JSON.writeValueAsString(spec));
	}

	@Override
	public ProductSpec fromDatabase(PlsqlJson json) {
		return json == null ? null : JSON.readValue(json.text(), ProductSpec.class);
	}
}
