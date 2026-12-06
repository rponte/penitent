package com.example.shop.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * Example 5, JSON: {@link ProductSpecs} calls {@code PRODUCT_SPECS_PKG} with Oracle's {@code JSON} type, as text, as a
 * {@code Map} or a {@code List}, and as a class of the application through a Jackson converter; and with a {@code CLOB}
 * checked {@code IS JSON}. Each test creates the product it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("JSON: a document as text, as a Map or a List, and as the application's class; a text column IS JSON")
class ProductSpecsTest {

	@Autowired ProductSpecs specs;
	@Autowired JdbcTemplate jdbc;

	@Test
	@DisplayName("a document is sent as text, and read back as Oracle wrote it: no spacing, 1.50 as 1.5")
	void sends_and_reads_text() {
		// arrange
		long product = productWith("SPEC-01");

		// act
		specs.saveSpec(product, "{ \"brand\" : \"Acme\", \"weightKg\" : 1.50 }");

		// assert
		assertThat(specs.specOf(product)).isEqualTo("{\"brand\":\"Acme\",\"weightKg\":1.5}");
	}

	@Test
	@DisplayName("a document is read as a Map: texts, BigDecimal numbers, and arrays as lists")
	void reads_a_map() {
		// arrange
		long product = productWith("SPEC-02");
		specs.saveSpec(product, "{\"brand\":\"Acme\",\"weightKg\":1.5,\"colors\":[\"black\",\"white\"]}");

		// act
		Map<String, Object> spec = specs.specAsMap(product);

		// assert
		assertThat(spec).containsOnlyKeys("brand", "weightKg", "colors");
		assertThat(spec.get("brand")).isEqualTo("Acme");
		assertThat((BigDecimal) spec.get("weightKg")).isEqualByComparingTo("1.5");
		assertThat(spec.get("colors")).isEqualTo(List.of("black", "white"));
	}

	@Test
	@DisplayName("a Map is sent as a document, which the PL/SQL reads with JSON_VALUE")
	void sends_a_map() {
		// arrange
		long product = productWith("SPEC-03");
		Map<String, Object> spec = new LinkedHashMap<>();
		spec.put("brand", "Acme");
		spec.put("weightKg", new BigDecimal("2.25"));

		// act
		specs.saveSpecAsMap(product, spec);

		// assert
		assertThat(specs.weightOf(product)).isEqualByComparingTo("2.25");
	}

	@Test
	@DisplayName("a document whose top is an array is read as a List")
	void reads_an_array() {
		// arrange
		long product = productWith("SPEC-04");
		specs.saveSpec(product, "{\"colors\":[\"red\",\"blue\"]}");

		// act
		List<Object> colors = specs.colorsOf(product);

		// assert
		assertThat(colors).containsExactly("red", "blue");
	}

	@Test
	@DisplayName("a NULL document is null, as text and as a Map")
	void reads_null() {
		// arrange
		long product = productWith("SPEC-05");

		// act, assert
		assertThat(specs.specOf(product)).isNull();
		assertThat(specs.specAsMap(product)).isNull();
	}

	@Test
	@DisplayName("the application's class goes and comes back through a Jackson converter")
	void converts_with_jackson() {
		// arrange
		long product = productWith("SPEC-06");
		ProductSpec spec = new ProductSpec("Acme", new BigDecimal("1.5"), List.of("black", "white"));

		// act
		specs.saveProductSpec(product, spec);

		// assert
		assertThat(specs.productSpecOf(product)).isEqualTo(spec);
		assertThat(specs.specOf(product)).isEqualTo("{\"brand\":\"Acme\",\"weightKg\":1.5,\"colors\":[\"black\",\"white\"]}");
	}

	@Test
	@DisplayName("a text that is not JSON is refused before the call, saying where, and nothing is saved")
	void refuses_text_that_is_not_json() {
		// arrange
		long product = productWith("SPEC-07");

		// act, assert
		assertThatThrownBy(() -> specs.saveSpec(product, "{'brand':'Acme'}"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the text is not JSON: Unexpected character");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_specs WHERE product_id = ?", Integer.class,
				product)).isZero();
	}

	@Test
	@DisplayName("a CLOB checked IS JSON keeps the text as written: the spacing and 24.90")
	void keeps_a_text_column_as_written() {
		// arrange
		long product = productWith("SPEC-08");
		String label = "{ \"title\" : \"Keyboard\", \"price\" : 24.90 }";

		// act
		specs.saveLabel(product, label);

		// assert
		assertThat(specs.labelOf(product)).isEqualTo(label);
	}

	@Test
	@DisplayName("a CLOB checked IS JSON is a plain text to Penitent: the database refuses what is not JSON")
	void the_database_checks_a_text_column() {
		// arrange
		long product = productWith("SPEC-09");

		// act, assert
		assertThatThrownBy(() -> specs.saveLabel(product, "{ \"title\" : "))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
						e -> assertThat(e.getCode()).isEqualTo(2290));
	}

	@Test
	@DisplayName("a PlsqlJson is equal to another by the document: the one sent equals the one Oracle wrote back")
	void a_document_equal_by_its_content() {
		// arrange
		long product = productWith("SPEC-10");
		String sent = "{ \"brand\" : \"Acme\", \"weightKg\" : 1.50 }";
		specs.saveSpec(product, sent);

		// act
		PlsqlJson back = specs.specDocumentOf(product);

		// assert
		assertThat(back.text()).isEqualTo("{\"brand\":\"Acme\",\"weightKg\":1.5}");
		assertThat(back).isEqualTo(PlsqlJson.of(sent));
		assertThat(back.map()).containsEntry("brand", "Acme");
	}

	@Test
	@DisplayName("a CLOB checked IS JSON as a PlsqlJson: sent as its text, kept as written, and read back as a document")
	void a_text_column_as_a_document() {
		// arrange
		long product = productWith("SPEC-11");
		PlsqlJson label = PlsqlJson.of("{ \"title\" : \"Keyboard\", \"price\" : 24.90 }");

		// act
		specs.saveLabelDocument(product, label);

		// assert
		PlsqlJson back = specs.labelDocumentOf(product);
		assertThat(back.text()).isEqualTo("{ \"title\" : \"Keyboard\", \"price\" : 24.90 }");
		assertThat(back).isEqualTo(label);
		assertThat((BigDecimal) back.map().get("price")).isEqualByComparingTo("24.90");
	}

	@Test
	@DisplayName("a PlsqlJson checks its text as it is made: what is not JSON never reaches the database")
	void a_document_checked_in_java() {
		// act, assert
		assertThatThrownBy(() -> PlsqlJson.of("{ \"title\" : "))
				.isInstanceOf(IllegalArgumentException.class);
	}

	/** A product with nothing but what the table needs; its id. */
	private long productWith(String sku) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, 10)", sku, "Product " + sku);
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}
}
