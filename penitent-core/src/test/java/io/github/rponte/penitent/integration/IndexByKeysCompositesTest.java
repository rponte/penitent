package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * An {@code INDEX BY PLS_INTEGER} of composites with its keys (#227): of an OBJECT, a {@code NULL} one as
 * {@code null}; of a table's {@code %ROWTYPE}; and of a package RECORD with a {@code TABLE OF} field; read and sent.
 */
class IndexByKeysCompositesTest extends OracleIntegrationTest {

	record Address(String street, Integer num) {
	}

	record KeyedRow(BigDecimal id, String name) {
	}

	record Bag(String label, List<String> names) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_COMPOSITES")
	interface Composites {
		Map<Integer, Address> addressesOf();

		String seenAddresses(Map<Integer, Address> value);

		Map<Integer, Address> echoAddresses(Map<Integer, Address> value);

		@PlsqlRoutine("SEEN_ADDRESSES")
		String seenAddressList(List<Address> value);

		Map<Integer, KeyedRow> rowsOf();

		String seenRows(Map<Integer, KeyedRow> value);

		Map<Integer, KeyedRow> echoRows(Map<Integer, KeyedRow> value);

		Map<Integer, Bag> bagsOf();

		String seenBags(Map<Integer, Bag> value);

		Map<Integer, Bag> echoBags(Map<Integer, Bag> value);
	}

	private final Composites composites = pkg(Composites.class);

	private static Map<Integer, Address> addresses() {
		Map<Integer, Address> map = new LinkedHashMap<>();
		map.put(-1, new Address("A", null));
		map.put(5, null);
		map.put(20, new Address("B", 2));
		return map;
	}

	@Test
	@DisplayName("of an OBJECT, read and sent, a NULL one as null, a NULL attribute as null; a List from 1")
	void of_objects() {
		assertThat(composites.addressesOf()).containsExactlyEntriesOf(addresses());
		assertThat(composites.seenAddresses(addresses())).isEqualTo("3: -1=A/- 5=NULL 20=B/2 ");
		assertThat(composites.echoAddresses(addresses())).containsExactlyEntriesOf(addresses());
		assertThat(composites.seenAddressList(List.of(new Address("C", 3)))).isEqualTo("1: 1=C/3 ");
	}

	@Test
	@DisplayName("of a table's %ROWTYPE, read and sent")
	void of_rows() {
		Map<Integer, KeyedRow> rows = new LinkedHashMap<>();
		rows.put(-2, new KeyedRow(BigDecimal.valueOf(2), null));
		rows.put(9, new KeyedRow(BigDecimal.ONE, "a"));

		assertThat(composites.rowsOf()).containsExactlyEntriesOf(rows);
		assertThat(composites.seenRows(rows)).isEqualTo("2: -2=2/- 9=1/a ");
		assertThat(composites.echoRows(rows)).containsExactlyEntriesOf(rows);
	}

	@Test
	@DisplayName("of a package RECORD with a TABLE OF field, read and sent, an empty one and a NULL one")
	void of_records_with_a_collection() {
		Map<Integer, Bag> bags = new LinkedHashMap<>();
		bags.put(1, new Bag("y", List.of()));
		bags.put(3, new Bag("x", List.of("a", "b")));
		Map<Integer, Bag> sent = new LinkedHashMap<>(bags);
		sent.put(7, new Bag("z", null));

		assertThat(composites.bagsOf()).containsExactlyEntriesOf(bags);
		assertThat(composites.seenBags(sent)).isEqualTo("3: 1=y/0 3=x/2 7=z/NULL ");
		assertThat(composites.echoBags(sent)).containsExactlyEntriesOf(sent);
	}
}
