package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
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
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An {@code INDEX BY PLS_INTEGER} field of a package RECORD (#227's phase 2), which the driver carries at its keys
 * from a {@code Map}, as a parameter (#643): read into a {@code Map<Integer, V>} with them, or a {@code List} without,
 * as before; sent from a {@code Map} at them, or from a {@code List} from 1, where the driver numbered it from 0, so it
 * was refused. In a RECORD returned, sent, {@code IN OUT}, nested in another, and as a {@code TABLE OF}'s element.
 */
class IndexByFieldsTest extends OracleIntegrationTest {

	record Rec(BigDecimal id, String name) {
	}

	record Holder(String title, Map<Integer, BigDecimal> qty, Map<Integer, Rec> stops, List<String> tags) {
	}

	record SortedHolder(String title, SortedMap<Integer, BigDecimal> qty, TreeMap<Integer, Rec> stops,
			List<String> tags) {
	}

	record ListHolder(String title, List<BigDecimal> qty, List<Rec> stops, List<String> tags) {
	}

	record Outer(String label, Holder inner) {
	}

	record HashHolder(String title, HashMap<Integer, BigDecimal> qty, Map<Integer, Rec> stops, List<String> tags) {
	}

	record LongHolder(String title, Map<Long, BigDecimal> qty, Map<Integer, Rec> stops, List<String> tags) {
	}

	record TagsAsMap(String title, Map<Integer, BigDecimal> qty, Map<Integer, Rec> stops, Map<Integer, String> tags) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_FIELDS")
	interface Fields {
		Holder holderOf();

		@PlsqlRoutine("HOLDER_OF")
		SortedHolder sortedHolderOf();

		@PlsqlRoutine("HOLDER_OF")
		ListHolder listHolderOf();

		String seen(Holder value);

		@PlsqlRoutine("SEEN")
		String seenList(ListHolder value);

		Holder echo(Holder value);

		void addHundred(PlsqlOut<Holder> value);

		String seenOuter(Outer value);

		Outer echoOuter(Outer value);

		String seenHolders(List<Holder> value);

		List<Holder> echoHolders(List<Holder> value);

		@PlsqlRoutine("HOLDER_OF")
		HashHolder hashHolderOf();

		@PlsqlRoutine("SEEN")
		String seenLong(LongHolder value);

		@PlsqlRoutine("HOLDER_OF")
		TagsAsMap tagsAsMap();
	}

	private final Fields fields = pkg(Fields.class);

	private static Map<Integer, BigDecimal> qty() {
		Map<Integer, BigDecimal> qty = new LinkedHashMap<>();
		qty.put(-5, BigDecimal.valueOf(9));
		qty.put(7, null);
		qty.put(42, BigDecimal.ONE);
		return qty;
	}

	private static Map<Integer, Rec> stops() {
		Map<Integer, Rec> stops = new LinkedHashMap<>();
		stops.put(-3, new Rec(BigDecimal.valueOf(2), null));
		stops.put(10, new Rec(BigDecimal.ONE, "a"));
		return stops;
	}

	private static final String SEEN = "t qty 3: -5=9 7=- 42=1 stops 2: -3=2/- 10=1/a";

	@Test
	@DisplayName("read into a Map with its keys, in their order, a TreeMap for a SortedMap, and into a List without")
	void read() {
		Holder holder = fields.holderOf();
		assertThat(holder.qty()).isInstanceOf(LinkedHashMap.class).containsExactlyEntriesOf(qty());
		assertThat(holder.stops()).containsExactlyEntriesOf(stops());
		SortedHolder sorted = fields.sortedHolderOf();
		assertThat(sorted.qty()).isInstanceOf(TreeMap.class).containsExactlyEntriesOf(qty());
		assertThat(sorted.stops()).containsExactlyEntriesOf(stops());
		ListHolder list = fields.listHolderOf();
		assertThat(list.qty()).containsExactly(BigDecimal.valueOf(9), null, BigDecimal.ONE);
	}

	@Test
	@DisplayName("sent from a Map at its keys, whatever its order, and from a List from 1; null and empty as empty")
	void sent() {
		assertThat(fields.seen(new Holder("t", new HashMap<>(qty()), stops(), null))).isEqualTo(SEEN);
		assertThat(fields.seenList(new ListHolder("t", List.of(BigDecimal.TEN, BigDecimal.ONE),
				List.of(new Rec(BigDecimal.ONE, "a")), null)))
				.isEqualTo("t qty 2: 1=10 2=1 stops 1: 1=1/a");
		assertThat(fields.seen(new Holder("t", null, Map.of(), null))).isEqualTo("t qty 0: stops 0:");
	}

	@Test
	@DisplayName("sent and read back, an IN OUT the routine adds to, nested in another RECORD, in a TABLE OF")
	void round_trip() {
		Holder holder = new Holder("t", qty(), stops(), List.of("x"));
		assertThat(fields.echo(holder)).isEqualTo(holder);

		PlsqlOut<Holder> out = PlsqlOut.of(new Holder("t", Map.of(7, BigDecimal.ONE), Map.of(), null));
		fields.addHundred(out);
		assertThat(out.get().qty()).containsExactly(Map.entry(7, BigDecimal.ONE), Map.entry(100, BigDecimal.valueOf(5)));

		Outer outer = new Outer("o", holder);
		assertThat(fields.seenOuter(outer)).isEqualTo("o " + SEEN);
		assertThat(fields.echoOuter(outer)).isEqualTo(outer);

		assertThat(fields.seenHolders(List.of(holder, holder))).isEqualTo("[" + SEEN + "][" + SEEN + "]");
		assertThat(fields.echoHolders(List.of(holder))).containsExactly(holder);
	}

	@Test
	@DisplayName("refused before the call: another Map than Map, SortedMap or TreeMap read, keys that are not Integer,"
			+ " a Map for a field that is not an INDEX BY")
	void refused() {
		assertThatThrownBy(fields::hashHolderOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("QTY of ")
				.hasMessageContaining("declare Map<Integer, V>, or SortedMap<Integer, V>, not HashMap");
		assertThatThrownBy(() -> fields.seenLong(new LongHolder("t", Map.of(1L, BigDecimal.ONE), Map.of(), null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("QTY of ")
				.hasMessageContaining("whose keys are Integer, not Long");
		assertThatThrownBy(fields::tagsAsMap).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("TAGS of ")
				.hasMessageContaining("not an INDEX BY");
	}
}
