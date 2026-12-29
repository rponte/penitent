package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code Map} in a block, as a parameter or as {@code :result}, says nothing of the Oracle type it is: JSON text, a
 * {@code JSON} value, or something else. A block has no dictionary to say it, so it is refused before the call, in
 * {@code validate} and at the first call, pointing at a {@code String} (#286). Before, a parameter failed in the driver
 * with {@code ORA-17004}, and a {@code :result} failed to convert after the block had run.
 */
class BlockMapRefusedTest extends OracleIntegrationTest {

	/** A converter of the application's own, which says what the Map is: here, text of its own format. */
	public static class MapAsPairs implements PlsqlConverter<Map<String, Object>, String> {
		@Override
		public String toDatabase(Map<String, Object> value) {
			return value.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(";"));
		}

		@Override
		public Map<String, Object> fromDatabase(String value) {
			Map<String, Object> map = new LinkedHashMap<>();
			for (String pair : value.split(";")) {
				String[] parts = pair.split("=");
				map.put(parts[0], parts[1]);
			}
			return map;
		}
	}

	interface MapParameter {
		@PlsqlBlock("""
				declare o json_object_t := json_object_t(:document);
				begin :result := o.get_string('sku'); end;""")
		String skuOf(Map<String, Object> document);
	}

	interface HashMapParameter {
		@PlsqlBlock("begin :result := case when :document is null then 'never' end; end;")
		String of(HashMap<String, Object> document);
	}

	interface MapResult {
		/** It raises: refused before the call, the block never runs. */
		@PlsqlBlock("begin raise_application_error(-20001, 'the block ran'); :result := '{}'; end;")
		Map<String, Object> document();
	}

	interface OptionalMapResult {
		@PlsqlBlock("begin raise_application_error(-20001, 'the block ran'); :result := '{}'; end;")
		Optional<Map<String, Object>> document();
	}

	interface Converted {
		@PlsqlBlock("begin :result := :pairs || ';c=3'; end;")
		@PlsqlConvert(MapAsPairs.class)
		Map<String, Object> withC(@PlsqlConvert(MapAsPairs.class) Map<String, Object> pairs);
	}

	interface AsText {
		@PlsqlBlock("""
				declare o json_object_t := json_object_t(:document);
				begin o.put('stock', 5); :result := o.to_clob; end;""")
		String withStock(String document);
	}

	@Test
	@DisplayName("a Map parameter is refused before the call, pointing at a String")
	void map_parameter_refused_at_the_call() {
		assertThatThrownBy(() -> pkg(MapParameter.class).skuOf(Map.of("sku", "MOUSE-81")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter document is a Map")
				.hasMessageContaining("String");
		assertThatThrownBy(() -> pkg(HashMapParameter.class).of(new HashMap<>()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter document is a HashMap");
	}

	@Test
	@DisplayName("and in validate")
	void map_parameter_refused_in_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(MapParameter.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter document is a Map");
	}

	@Test
	@DisplayName("a Map :result is refused before the call, so the block never runs")
	void map_result_refused_at_the_call() {
		assertThatThrownBy(() -> pkg(MapResult.class).document())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is a Map")
				.hasMessageContaining("String");
		assertThatThrownBy(() -> pkg(OptionalMapResult.class).document())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is a Map");
	}

	@Test
	@DisplayName("and in validate")
	void map_result_refused_in_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(MapResult.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is a Map");
	}

	@Test
	@DisplayName("a Map with a converter of the application's own says what it is, and goes through it")
	void converted_map_goes_through() {
		Map<String, Object> pairs = new LinkedHashMap<>();
		pairs.put("a", "1");
		pairs.put("b", "2");

		assertThat(pkg(Converted.class).withC(pairs)).containsExactly(Map.entry("a", "1"), Map.entry("b", "2"),
				Map.entry("c", "3"));
	}

	@Test
	@DisplayName("the way out the message points at: the JSON text as a String, converted in the block")
	void json_as_text_works() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 has no JSON in SQL or PL/SQL, which came with 12c (#685)");
		assertThat(pkg(AsText.class).withStock("{\"sku\":\"MOUSE-81\"}")).isEqualTo("{\"sku\":\"MOUSE-81\",\"stock\":5}");
	}
}
