package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.IndexByTest.Quantity;
import io.github.rponte.penitent.integration.IndexByTest.QuantityConverter;

/**
 * An {@code INDEX BY PLS_INTEGER} read with its keys, as a {@code Map<Integer, V>} (#227): a return value and an
 * {@code OUT}, in the order of its keys, a {@code LinkedHashMap} or, declared {@code SortedMap}, a {@code TreeMap}.
 * Read as a {@code List}, it is called as it was, its keys lost.
 */
class IndexByKeysReadTest extends OracleIntegrationTest {

	record Rec(BigDecimal id, String name) {
	}

	record Address(String street, Integer num) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_KEYS")
	interface Keys {
		Map<Integer, BigDecimal> sparse();

		@PlsqlRoutine("SPARSE")
		SortedMap<Integer, BigDecimal> sparseSorted();

		@PlsqlRoutine("SPARSE")
		TreeMap<Integer, BigDecimal> sparseTree();

		@PlsqlRoutine("SPARSE")
		List<BigDecimal> sparseList();

		Map<Integer, BigDecimal> none();

		void sparseOut(PlsqlOut<Map<Integer, BigDecimal>> value);

		Map<Integer, Rec> recsOf();

		Map<Integer, java.sql.Timestamp> datesOf();

		@PlsqlRoutine("SPARSE")
		@PlsqlConvert(QuantityConverter.class)
		Map<Integer, Quantity> sparseQuantities();

		@PlsqlRoutine("SPARSE")
		HashMap<Integer, BigDecimal> sparseHashMap();

		@PlsqlRoutine("SPARSE")
		Map<Long, BigDecimal> sparseLongKeys();
	}

	@PlsqlPackage("FIXTURE_INDEX_BY")
	interface Others {
		@PlsqlRoutine("READ_ADDRESSES")
		Map<Integer, Address> addresses();

		@PlsqlRoutine("READ_TIME_ZONES")
		Map<Integer, OffsetDateTime> timeZones();

		@PlsqlRoutine("TEXT_KEYS")
		Map<Integer, String> textKeys();
	}

	@PlsqlPackage("FIXTURE_COMPOSITES")
	interface NotIndexBy {
		@PlsqlRoutine("ECHO_NAMES")
		Map<Integer, String> echoNames(List<String> value);
	}

	private final Keys keys = pkg(Keys.class);

	private static Map<Integer, BigDecimal> sparseMap() {
		Map<Integer, BigDecimal> map = new LinkedHashMap<>();
		map.put(-5, BigDecimal.valueOf(9));
		map.put(7, BigDecimal.valueOf(3));
		map.put(8, null);
		map.put(42, BigDecimal.ONE);
		return map;
	}

	@Test
	@DisplayName("a return value, its sparse and negative keys kept, in their order, a NULL element included")
	void return_value() {
		Map<Integer, BigDecimal> read = keys.sparse();

		assertThat(read).isInstanceOf(LinkedHashMap.class).containsExactlyEntriesOf(sparseMap());
	}

	@Test
	@DisplayName("declared SortedMap or TreeMap, a TreeMap")
	void sorted() {
		assertThat(keys.sparseSorted()).isInstanceOf(TreeMap.class).containsExactlyEntriesOf(sparseMap());
		assertThat(keys.sparseTree()).containsExactlyEntriesOf(sparseMap());
	}

	@Test
	@DisplayName("read as a List, as it was: its values in the order of the keys, which are lost")
	void as_a_list() {
		assertThat(keys.sparseList()).containsExactly(BigDecimal.valueOf(9), BigDecimal.valueOf(3), null,
				BigDecimal.ONE);
	}

	@Test
	@DisplayName("empty, an empty Map, never null")
	void empty() {
		assertThat(keys.none()).isNotNull().isEmpty();
	}

	@Test
	@DisplayName("an OUT")
	void out() {
		PlsqlOut<Map<Integer, BigDecimal>> value = new PlsqlOut<>();
		keys.sparseOut(value);

		assertThat(value.get()).containsExactlyEntriesOf(sparseMap());
	}

	@Test
	@DisplayName("of a package RECORD, of an OBJECT, of DATEs and of TIMESTAMP WITH TIME ZONE")
	void elements() {
		assertThat(keys.recsOf()).containsExactly(Map.entry(-3, new Rec(BigDecimal.valueOf(2), null)),
				Map.entry(10, new Rec(BigDecimal.ONE, "a")));
		// a Timestamp, as a List of them, since the driver gives a LocalDateTime there as null (#639)
		assertThat(keys.datesOf()).containsExactly(Map.entry(2, java.sql.Timestamp.valueOf("2026-12-27 10:30:15")));
		Others others = pkg(Others.class);
		assertThat(others.addresses()).containsExactly(Map.entry(1, new Address("Street A", 1)));
		assertThat(others.timeZones()).containsExactly(
				Map.entry(1, OffsetDateTime.parse("2018-01-15T10:30:00-03:00")));
	}

	@Test
	@DisplayName("a converter of the values")
	void converter() {
		assertThat(keys.sparseQuantities()).containsExactly(Map.entry(-5, new Quantity(BigDecimal.valueOf(9))),
				Map.entry(7, new Quantity(BigDecimal.valueOf(3))), Map.entry(8, new Quantity(null)),
				Map.entry(42, new Quantity(BigDecimal.ONE)));
	}

	@Test
	@DisplayName("refused before the call: another Map than Map, SortedMap or TreeMap, a key not Integer, an INDEX BY"
			+ " VARCHAR2, a collection that is not an INDEX BY")
	void refused() {
		assertThatThrownBy(keys::sparseHashMap).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value")
				.hasMessageContaining("declare Map<Integer, V>, or SortedMap<Integer, V>, not HashMap");
		assertThatThrownBy(keys::sparseLongKeys).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("INDEX BY PLS_INTEGER, whose keys are Integer, not Long");
		assertThatThrownBy(() -> pkg(Others.class).textKeys()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("whose keys are String, not Integer: declare Map<String, V>");
		assertThatThrownBy(() -> pkg(NotIndexBy.class).echoNames(List.of("a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("a collection that is not an INDEX BY")
				.hasMessageContaining("declare List<T>");
	}
}
