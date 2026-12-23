package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import io.github.rponte.penitent.internal.dialect.OracleDialect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Which objects' numbers the signature query reads by (#378): Oracle 12.2 pushes one number into its container
 * database's view, never several, which took about 640 ms for 30 standalone routines, against about 113 ms by their
 * names (#354).
 */
class SignaturesByObjectTest {

	@Test
	@DisplayName("a package's routines: by its number, on every version")
	void a_package() {
		Map<String, Long> numbers = Map.of("PLUS", 7L, "MINUS", 7L);
		assertThat(Dictionary.byObjects(List.of("PLUS", "MINUS"), numbers, OracleDialect.of(12).dictionary())).containsExactly(7L);
		assertThat(Dictionary.byObjects(List.of("PLUS", "MINUS"), numbers, OracleDialect.of(19).dictionary())).containsExactly(7L);
	}

	@Test
	@DisplayName("one standalone routine: by its number, on every version")
	void one_standalone_routine() {
		assertThat(Dictionary.byObjects(List.of("FN_1"), Map.of("FN_1", 11L), OracleDialect.of(12).dictionary())).containsExactly(11L);
		assertThat(Dictionary.byObjects(List.of("FN_1"), Map.of("FN_1", 11L), OracleDialect.of(19).dictionary())).containsExactly(11L);
	}

	@Test
	@DisplayName("several standalone routines: by their numbers from 18c on, by their names before")
	void several_standalone_routines() {
		Map<String, Long> numbers = Map.of("FN_1", 11L, "FN_2", 12L);
		assertThat(Dictionary.byObjects(List.of("FN_1", "FN_2"), numbers, OracleDialect.of(12).dictionary())).isEmpty();
		assertThat(Dictionary.byObjects(List.of("FN_1", "FN_2"), numbers, OracleDialect.of(18).dictionary())).containsExactly(11L, 12L);
	}

	@Test
	@DisplayName("a name without a number: by the names, on every version")
	void a_name_without_a_number() {
		assertThat(Dictionary.byObjects(List.of("FN_1", "FN_2"), Map.of("FN_1", 11L), OracleDialect.of(19).dictionary())).isEmpty();
	}
}
