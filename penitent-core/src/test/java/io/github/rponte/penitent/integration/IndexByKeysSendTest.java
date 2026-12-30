package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.IndexByTest.Quantity;
import io.github.rponte.penitent.integration.IndexByTest.QuantityConverter;

/**
 * An {@code INDEX BY PLS_INTEGER} sent (#227), which the driver writes from index 0: as an {@code IN} and an
 * {@code IN OUT}, through a block that puts each value at its key. A {@code Map<Integer, V>} with its keys, any
 * {@code Map}, {@code null} as an empty one, since an {@code INDEX BY} is never {@code NULL} in PL/SQL; a
 * {@code List<T>} from index 1, as a {@code TABLE OF} is numbered.
 */
class IndexByKeysSendTest extends OracleIntegrationTest {

	record Rec(BigDecimal id, String name) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_KEYS")
	interface Keys {
		String seen(Map<Integer, BigDecimal> value);

		@PlsqlRoutine("SEEN")
		String seenList(List<BigDecimal> value);

		@PlsqlRoutine("SEEN")
		String seenArray(BigDecimal[] value);

		Map<Integer, BigDecimal> echo(Map<Integer, BigDecimal> value);

		@PlsqlRoutine("ECHO")
		List<BigDecimal> echoList(List<BigDecimal> value);

		void addHundred(PlsqlOut<Map<Integer, BigDecimal>> value);

		@PlsqlRoutine("ADD_HUNDRED")
		void addHundredList(PlsqlOut<List<BigDecimal>> value);

		String seenRecs(Map<Integer, Rec> value);

		String seenDates(Map<Integer, LocalDateTime> value);

		String seenNames(Map<Integer, String> value);

		@PlsqlRoutine("SEEN")
		String seenQuantities(@PlsqlConvert(QuantityConverter.class) Map<Integer, Quantity> value);

		String seenTwo(Map<Integer, BigDecimal> first, Boolean flag, List<Rec> second);

		@PlsqlRoutine("SEEN")
		String seenLongKeys(Map<Long, BigDecimal> value);
	}

	private final Keys keys = pkg(Keys.class);

	private static Map<Integer, BigDecimal> sparse() {
		Map<Integer, BigDecimal> map = new HashMap<>();
		map.put(42, BigDecimal.ONE);
		map.put(-5, BigDecimal.valueOf(9));
		map.put(8, null);
		map.put(7, BigDecimal.valueOf(3));
		return map;
	}

	@Test
	@DisplayName("a Map, its sparse and negative keys and a NULL value, whatever its order")
	void a_map() {
		assertThat(keys.seen(sparse())).isEqualTo("4: -5=9 7=3 8=- 42=1 ");
		assertThat(keys.seen(new TreeMap<>(sparse()))).isEqualTo("4: -5=9 7=3 8=- 42=1 ");
	}

	@Test
	@DisplayName("empty, and null as an empty one, which is what NULL is for an INDEX BY")
	void empty_and_null() {
		assertThat(keys.seen(Map.of())).isEqualTo("0: ");
		assertThat(keys.seen(null)).isEqualTo("0: ");
	}

	@Test
	@DisplayName("a List and an array, from index 1, an empty and a null one")
	void a_list() {
		assertThat(keys.seenList(Arrays.asList(BigDecimal.TEN, null, BigDecimal.ONE))).isEqualTo("3: 1=10 2=- 3=1 ");
		assertThat(keys.seenArray(new BigDecimal[] { BigDecimal.ONE })).isEqualTo("1: 1=1 ");
		assertThat(keys.seenList(List.of())).isEqualTo("0: ");
		assertThat(keys.seenList(null)).isEqualTo("0: ");
	}

	@Test
	@DisplayName("sent and read back, as a Map and as a List")
	void round_trip() {
		Map<Integer, BigDecimal> expected = new LinkedHashMap<>();
		expected.put(-5, BigDecimal.valueOf(9));
		expected.put(7, BigDecimal.valueOf(3));
		expected.put(8, null);
		expected.put(42, BigDecimal.ONE);
		assertThat(keys.echo(sparse())).containsExactlyEntriesOf(expected);
		assertThat(keys.echoList(List.of(BigDecimal.ONE, BigDecimal.TEN))).containsExactly(BigDecimal.ONE,
				BigDecimal.TEN);
	}

	@Test
	@DisplayName("an IN OUT, the routine adding a key, as a Map and as a List")
	void in_out() {
		PlsqlOut<Map<Integer, BigDecimal>> map = PlsqlOut.of(Map.of(7, BigDecimal.valueOf(3)));
		keys.addHundred(map);
		assertThat(map.get()).containsExactly(Map.entry(7, BigDecimal.valueOf(3)), Map.entry(100, BigDecimal.valueOf(5)));

		PlsqlOut<List<BigDecimal>> list = PlsqlOut.of(List.of(BigDecimal.valueOf(3)));
		keys.addHundredList(list);
		assertThat(list.get()).containsExactly(BigDecimal.valueOf(3), BigDecimal.valueOf(5));
	}

	@Test
	@DisplayName("of a package RECORD, a null one as NULL fields; of DATEs; of texts; through a converter")
	void elements() {
		Map<Integer, Rec> recs = new LinkedHashMap<>();
		recs.put(10, new Rec(BigDecimal.ONE, "a"));
		recs.put(-3, null);
		assertThat(keys.seenRecs(recs)).isEqualTo("2: -3=-/- 10=1/a ");
		assertThat(keys.seenDates(Map.of(2, LocalDateTime.of(2026, 12, 27, 10, 30, 15))))
				.isEqualTo("1: 2=2026-12-27 10:30:15 ");
		assertThat(keys.seenNames(Map.of(5, "x"))).isEqualTo("1: 5=x ");
		assertThat(keys.seenQuantities(Map.of(1, new Quantity(BigDecimal.TEN)))).isEqualTo("1: 1=10 ");
	}

	@Test
	@DisplayName("two in one call, with a BOOLEAN between them, each at its place in the block")
	void two_in_one_call() {
		assertThat(keys.seenTwo(Map.of(7, BigDecimal.ONE), true, List.of(new Rec(BigDecimal.TEN, "b"))))
				.isEqualTo("1: 7=1 | T | 1: 1=10/b ");
	}

	@Test
	@DisplayName("refused before the call: a null key, a text beyond the element's length, keys that are not Integer")
	void refused() {
		Map<Integer, BigDecimal> nullKey = new HashMap<>();
		nullKey.put(null, BigDecimal.ONE);
		assertThatThrownBy(() -> keys.seen(nullKey)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of ")
				.hasMessageContaining("a null key");
		assertThatThrownBy(() -> keys.seenNames(Map.of(5, "x".repeat(11)))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("VARCHAR2(10");
		assertThatThrownBy(() -> keys.seenLongKeys(Map.of(1L, BigDecimal.ONE))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("whose keys are Integer, not Long");
	}

	@Test
	@DisplayName("called directly, the keys carried by the driver, a Map's both ways (#643): no block around the call")
	void called_directly() {
		assumePackageTypesBound();
		List<String> sql = new CopyOnWriteArrayList<>();
		Keys recorded = PlsqlPackages.create(Keys.class, recording(DATA_SOURCE, sql));

		assertThat(recorded.echo(sparse())).hasSize(4);
		recorded.addHundred(PlsqlOut.of(Map.of(7, BigDecimal.ONE)));
		// besides the dictionary's lookups, as the first call of a method makes
		assertThat(sql).contains("{? = call PENITENT_IT_CORE.FIXTURE_INDEX_BY_KEYS.ECHO(P_VALUE => ?)}",
				"{call PENITENT_IT_CORE.FIXTURE_INDEX_BY_KEYS.ADD_HUNDRED(P_VALUE => ?)}")
				.noneMatch(text -> text.contains("DBMS_SQL") || text.contains("ECHO") && text.startsWith("DECLARE"));
	}

	/** {@code dataSource}, whose connections record the SQL of each call they prepare. */
	private static DataSource recording(DataSource dataSource, List<String> sql) {
		return (DataSource) Proxy.newProxyInstance(IndexByKeysSendTest.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (p, m, a) -> {
					Object result = m.invoke(dataSource, a);
					if (!(result instanceof Connection connection)) {
						return result;
					}
					return Proxy.newProxyInstance(IndexByKeysSendTest.class.getClassLoader(),
							new Class<?>[] { Connection.class }, (cp, cm, ca) -> {
								if (cm.getName().equals("prepareCall")) {
									sql.add((String) ca[0]);
								}
								try {
									return cm.invoke(connection, ca);
								} catch (java.lang.reflect.InvocationTargetException e) {
									throw e.getCause();
								}
							});
				});
	}
}
