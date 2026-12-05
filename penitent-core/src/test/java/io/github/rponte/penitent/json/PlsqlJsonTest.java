package io.github.rponte.penitent.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The value type alone, with no database: creating one, reading its document, and equality by the document (#136). */
class PlsqlJsonTest {

	@Test
	@DisplayName("of(String) keeps the text as given")
	void keeps_the_text() {
		PlsqlJson json = PlsqlJson.of("{ \"sku\" : \"MOUSE-81\" }");

		assertThat(json.text()).isEqualTo("{ \"sku\" : \"MOUSE-81\" }");
		assertThat(json).hasToString("{ \"sku\" : \"MOUSE-81\" }");
	}

	@Test
	@DisplayName("of(String) validates the text at once")
	void validates_the_text() {
		assertThatThrownBy(() -> PlsqlJson.of("{\"a\":}"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("not JSON");
		assertThatThrownBy(() -> PlsqlJson.of("  "))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("empty");
		assertThatThrownBy(() -> PlsqlJson.of("{\"a\":1,\"a\":2}"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("twice");
		assertThatThrownBy(() -> PlsqlJson.of("{\"big\":1e200}"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("NUMBER");
	}

	@Test
	@DisplayName("a null is SQL NULL, which is a Java null, not a PlsqlJson")
	void null_is_refused() {
		assertThatThrownBy(() -> PlsqlJson.of((String) null))
				.isInstanceOf(NullPointerException.class)
				.hasMessageContaining("SQL NULL");
		assertThatThrownBy(() -> PlsqlJson.of((Map<String, ?>) null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> PlsqlJson.of((List<?>) null)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("of(Map) and of(List) write the text")
	void writes_a_map_and_a_list() {
		Map<String, Object> order = new LinkedHashMap<>();
		order.put("sku", "MOUSE-81");
		order.put("price", new BigDecimal("24.90"));
		order.put("tags", List.of("usb", "wireless"));

		assertThat(PlsqlJson.of(order).text())
				.isEqualTo("{\"sku\":\"MOUSE-81\",\"price\":24.90,\"tags\":[\"usb\",\"wireless\"]}");
		assertThat(PlsqlJson.of(Arrays.asList(1, true, null)).text()).isEqualTo("[1,true,null]");
		assertThatThrownBy(() -> PlsqlJson.of(Map.of("when", java.time.LocalDate.of(2026, 12, 4))))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("$.when");
	}

	@Test
	@DisplayName("map() gives an object, a new and mutable copy on each call")
	void map_gives_a_copy() {
		PlsqlJson json = PlsqlJson.of("{\"sku\":\"MOUSE-81\",\"price\":24.9,\"stock\":{\"sp\":5}}");

		Map<String, Object> map = json.map();
		assertThat(map).containsExactly(Map.entry("sku", "MOUSE-81"), Map.entry("price", new BigDecimal("24.9")),
				Map.entry("stock", Map.of("sp", new BigDecimal("5"))));
		map.put("sku", "changed");
		assertThat(json.map()).containsEntry("sku", "MOUSE-81").isNotSameAs(map);
	}

	@Test
	@DisplayName("list() gives an array, a new and mutable copy on each call")
	void list_gives_a_copy() {
		PlsqlJson json = PlsqlJson.of("[1,\"two\",null,[3]]");

		List<Object> list = json.list();
		assertThat(list).containsExactly(new BigDecimal("1"), "two", null, List.of(new BigDecimal("3")));
		list.add("four");
		assertThat(json.list()).hasSize(4);
	}

	@Test
	@DisplayName("map() on an array, and list() on an object, point at the other")
	void wrong_form_points_at_the_right_one() {
		assertThatThrownBy(() -> PlsqlJson.of("[1]").map())
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON array")
				.hasMessageContaining("list()");
		assertThatThrownBy(() -> PlsqlJson.of("{}").list())
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON object")
				.hasMessageContaining("map()");
		assertThatThrownBy(() -> PlsqlJson.of("42").map())
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON number")
				.hasMessageContaining("value()");
	}

	@Test
	@DisplayName("value() gives the document whatever it is, a scalar at the top included")
	void value_gives_any_document() {
		assertThat(PlsqlJson.of("\"abc\"").value()).isEqualTo("abc");
		assertThat(PlsqlJson.of("42").value()).isEqualTo(new BigDecimal("42"));
		assertThat(PlsqlJson.of("true").value()).isEqualTo(Boolean.TRUE);
		assertThat(PlsqlJson.of("{\"a\":1}").value()).isEqualTo(Map.of("a", new BigDecimal("1")));
		assertThat(PlsqlJson.of("[1]").value()).isEqualTo(List.of(new BigDecimal("1")));
	}

	@Test
	@DisplayName("value(type) gives a scalar at the top as the type asked, a number converted exactly")
	void typed_scalar() {
		assertThat(PlsqlJson.of("42").value(Integer.class)).isEqualTo(42);
		assertThat(PlsqlJson.of("42").value(int.class)).isEqualTo(42);
		assertThat(PlsqlJson.of("42").value(Long.class)).isEqualTo(42L);
		// the driver's parser keeps a number's value, as Oracle's NUMBER does, not its written form
		assertThat(PlsqlJson.of("24.90").value(BigDecimal.class)).isEqualTo(new BigDecimal("24.9"));
		assertThat(PlsqlJson.of("0.5").value(Double.class)).isEqualTo(0.5);
		assertThat(PlsqlJson.of("12345678901234567890").value(java.math.BigInteger.class))
				.isEqualTo(new java.math.BigInteger("12345678901234567890"));
		assertThat(PlsqlJson.of("true").value(Boolean.class)).isTrue();
		assertThat(PlsqlJson.of("false").value(boolean.class)).isFalse();
		assertThat(PlsqlJson.of("\"abc\"").value(String.class)).isEqualTo("abc");
	}

	@Test
	@DisplayName("value(type) gives an object or an array too, and anything as Object")
	void typed_object_and_array() {
		assertThat(PlsqlJson.of("{\"a\":1}").value(Map.class)).isEqualTo(Map.of("a", new BigDecimal("1")));
		assertThat(PlsqlJson.of("[1]").value(List.class)).isEqualTo(List.of(new BigDecimal("1")));
		assertThat(PlsqlJson.of("[1]").value(Object.class)).isEqualTo(List.of(new BigDecimal("1")));
	}

	@Test
	@DisplayName("value(String.class) is a JSON string's value, not the document's text")
	void string_is_the_value_not_the_text() {
		assertThat(PlsqlJson.of("\"a\\\"b\"").value(String.class)).isEqualTo("a\"b");
		assertThatThrownBy(() -> PlsqlJson.of("42").value(String.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON number")
				.hasMessageContaining("text()");
	}

	@Test
	@DisplayName("value(type) refuses a number the type does not hold exactly, rather than rounding it")
	void typed_number_not_rounded() {
		assertThatThrownBy(() -> PlsqlJson.of("42.5").value(Integer.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("42.5")
				.hasMessageContaining("Integer");
		assertThatThrownBy(() -> PlsqlJson.of("1e20").value(Long.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("Long");
	}

	@Test
	@DisplayName("value(type) of another form says what the document is and which method reads it")
	void typed_wrong_form() {
		assertThatThrownBy(() -> PlsqlJson.of("{\"a\":1}").value(Integer.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON object")
				.hasMessageContaining("map()");
		assertThatThrownBy(() -> PlsqlJson.of("\"42\"").value(Integer.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON string")
				.hasMessageContaining("value(String.class)");
		assertThatThrownBy(() -> PlsqlJson.of("1").value(Boolean.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a JSON number");
		assertThatThrownBy(() -> PlsqlJson.of("[1]").value(Map.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("list()");
	}

	@Test
	@DisplayName("value(type) of the JSON null is null, but not for a primitive")
	void typed_json_null() {
		assertThat(PlsqlJson.of("null").value(Integer.class)).isNull();
		assertThat(PlsqlJson.of("null").value(String.class)).isNull();
		assertThatThrownBy(() -> PlsqlJson.of("null").value(int.class))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("the JSON null")
				.hasMessageContaining("Integer");
	}

	@Test
	@DisplayName("value(type) of a type JSON has no form for is refused, naming the ones it reads")
	void typed_unsupported() {
		assertThatThrownBy(() -> PlsqlJson.of("\"2026-12-04\"").value(java.time.LocalDate.class))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("LocalDate")
				.hasMessageContaining("value(String.class)");
		assertThatThrownBy(() -> PlsqlJson.of("{}").value(LinkedHashMap.class))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Map");
		assertThatThrownBy(() -> PlsqlJson.of("{}").value(null)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("the JSON null is a document, whose value() is null, apart from SQL NULL")
	void json_null_is_a_document() {
		PlsqlJson json = PlsqlJson.of("null");

		assertThat(json.value()).isNull();
		assertThat(json.text()).isEqualTo("null");
		assertThat(json).isEqualTo(PlsqlJson.of(" null "));
	}

	@Test
	@DisplayName("equality is by the document: key order and whitespace do not count, numbers compare by value")
	void equality_by_document() {
		PlsqlJson sent = PlsqlJson.of("{\"sku\": \"MOUSE-81\", \"price\": 24.90, \"stock\": {\"sp\": 5, \"rj\": 1.0}}");
		PlsqlJson back = PlsqlJson.of("{\"stock\":{\"rj\":1,\"sp\":5},\"price\":24.9,\"sku\":\"MOUSE-81\"}");

		assertThat(sent).isEqualTo(back).hasSameHashCodeAs(back);
		assertThat(PlsqlJson.of("0.0")).isEqualTo(PlsqlJson.of("0")).hasSameHashCodeAs(PlsqlJson.of("0"));
		assertThat(PlsqlJson.of("1e2")).isEqualTo(PlsqlJson.of("100"));
	}

	@Test
	@DisplayName("but an array's order counts, and so do a value's type and a key's presence")
	void what_equality_tells_apart() {
		assertThat(PlsqlJson.of("[1,2]")).isNotEqualTo(PlsqlJson.of("[2,1]"));
		assertThat(PlsqlJson.of("{\"a\":\"1\"}")).isNotEqualTo(PlsqlJson.of("{\"a\":1}"));
		assertThat(PlsqlJson.of("{\"a\":null}")).isNotEqualTo(PlsqlJson.of("{}"));
		assertThat(PlsqlJson.of("{}")).isNotEqualTo("{}");
	}

	@Test
	@DisplayName("of(Map) and of(String) of the same document are equal")
	void same_document_from_either_way() {
		Map<String, Object> order = new LinkedHashMap<>();
		order.put("price", 24.9);
		order.put("tags", new ArrayList<>(List.of("usb")));

		assertThat(PlsqlJson.of(order)).isEqualTo(PlsqlJson.of("{\"tags\":[\"usb\"],\"price\":24.90}"));
	}
}
