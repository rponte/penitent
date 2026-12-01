package com.example.shop.json;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;

/**
 * {@code PRODUCT_SPECS_PKG}, of {@code R__product_specs_pkg.sql}: Oracle's {@code JSON} type as the document's text,
 * as a {@code Map} or a {@code List}, and as the application's own class through a converter; and a {@code CLOB}
 * checked {@code IS JSON}, which is a plain text to Penitent. No JSON library is needed but for the converter.
 */
@PlsqlPackage("PRODUCT_SPECS_PKG")
public interface ProductSpecs {

	/** The document as its text, checked as JSON before the call: a typo fails in Java, never in the database. */
	void saveSpec(long productId, String spec);

	/** The same routine, with the document as an object: a {@code Map} of texts, numbers, lists and maps. */
	@PlsqlRoutine("SAVE_SPEC")
	void saveSpecAsMap(long productId, Map<String, Object> spec);

	/** The document as Oracle writes it: without the sent spacing, and each number by its value; {@code null} for NULL. */
	String specOf(long productId);

	/** The same document as an object, its numbers {@code BigDecimal}s and its arrays {@code List}s. */
	@PlsqlRoutine("SPEC_OF")
	Map<String, Object> specAsMap(long productId);

	/** A document whose top is an array. */
	List<Object> colorsOf(long productId);

	/** A value the PL/SQL reads from the document, with {@code JSON_VALUE}. */
	BigDecimal weightOf(long productId);

	/** The application's own class, written and read by the converter, with Jackson. */
	@PlsqlRoutine("SAVE_SPEC")
	void saveProductSpec(long productId, @PlsqlConvert(ProductSpecJson.class) ProductSpec spec);

	/** The same converter, on the method, for its return value. */
	@PlsqlRoutine("SPEC_OF")
	@PlsqlConvert(ProductSpecJson.class)
	ProductSpec productSpecOf(long productId);

	/** A {@code CLOB} the column checks {@code IS JSON}: a plain text here, which the database checks, not Penitent. */
	void saveLabel(long productId, String label);

	/** The same text, as it was written: a {@code CLOB} keeps the spacing and {@code 24.90}. */
	String labelOf(long productId);
}
