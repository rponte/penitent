package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * An object type holding an object type and collections, and a collection of the schema as an argument, matched by
 * value (#259): a nested object attribute by attribute, a collection element by element and in order, an empty one
 * apart from a NULL one, and a NULL element apart from a missing one; a nested table, a VARRAY and a collection of
 * collections alike.
 */
class MatchCompositeCollectionsTest {

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesShipment(Shipment pShipment);

		BigDecimal takesItems(List<Item> pItems);

		BigDecimal takesTags(List<String> pTags);

		BigDecimal takesCodes(List<BigDecimal> pCodes);

		BigDecimal takesMatrix(List<List<String>> pMatrix);

		BigDecimal takesStamps(List<OffsetDateTime> pStamps);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_CALLS")
	interface Calls {
		BigDecimal sparseItemsFromPlsql();
	}

	/** FREIGHT_ITEM_T. */
	record Item(Long id, String uf) {
	}

	/** FREIGHT_SHIPMENT_T: an object type, a nested table of them, a nested table of text and a VARRAY of numbers. */
	record Shipment(String code, Item item, List<Item> items, List<String> tags, List<BigDecimal> codes) {
	}

	private static final Item SP = new Item(1L, "SP");
	private static final Item CE = new Item(2L, "CE");

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(Args.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/**
	 * Stubs {@code value}, calls with it and with each of {@code others}, which no stub matches, and verifies each by
	 * value, once.
	 */
	@SafeVarargs
	private <T> void matches(BiFunction<Args, T, BigDecimal> routine, T value, T... others) {
		Args mock = mocks.mock(Args.class);
		when(routine.apply(mock, value)).thenReturn(BigDecimal.ONE);

		assertThat(routine.apply(args, value)).isEqualByComparingTo("1");
		for (T other : others) {
			assertThatThrownBy(() -> routine.apply(args, other)).isInstanceOfSatisfying(
					PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		routine.apply(verify(mock), value);
		for (T other : others) {
			routine.apply(verify(mock), other);
		}
	}

	private static Shipment shipment(Item item, List<Item> items, List<String> tags, List<BigDecimal> codes) {
		return new Shipment("S1", item, items, tags, codes);
	}

	@Test
	@DisplayName("an object type holding an object type, collections and a VARRAY, each part counting")
	void nested() {
		List<Item> items = List.of(SP, CE);
		List<String> tags = List.of("fragile");
		List<BigDecimal> codes = List.of(BigDecimal.ONE, BigDecimal.TEN);
		matches(Args::takesShipment, shipment(SP, items, tags, codes),
				shipment(new Item(1L, "RJ"), items, tags, codes),
				shipment(SP, List.of(SP, new Item(2L, "RJ")), tags, codes),
				shipment(SP, List.of(CE, SP), tags, codes),
				shipment(SP, List.of(SP), tags, codes),
				shipment(SP, items, List.of("fragile", "heavy"), codes),
				shipment(SP, items, tags, List.of(BigDecimal.TEN, BigDecimal.ONE)),
				new Shipment("S2", SP, items, tags, codes));
	}

	@Test
	@DisplayName("a NULL nested object, collection or element, each apart from an empty or a NULL-attributed one")
	void nested_nulls() {
		List<String> tags = List.of("fragile");
		matches(Args::takesShipment, shipment(null, null, null, null),
				shipment(new Item(null, null), null, null, null),
				shipment(null, List.of(), null, null),
				shipment(null, Arrays.asList((Item) null), null, null),
				shipment(null, null, List.of(), null),
				shipment(null, null, Arrays.asList((String) null), null),
				shipment(null, null, tags, null),
				shipment(null, null, null, List.of()));
	}

	@Test
	@DisplayName("a nested table of object types, in order, an empty one apart from a NULL one")
	void collection_of_objects() {
		matches(Args::takesItems, List.of(SP, CE),
				List.of(CE, SP),
				List.of(SP),
				List.of(SP, CE, CE),
				List.of(SP, new Item(2L, null)),
				Arrays.asList(SP, null),
				List.of());
	}

	@Test
	@DisplayName("an empty collection, and a NULL one with isNull(), each apart")
	void empty_and_null_collection() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItems(List.of())).thenReturn(BigDecimal.ONE);
		when(mock.takesItems(isNull())).thenReturn(BigDecimal.TEN);

		assertThat(args.takesItems(List.of())).isEqualByComparingTo("1");
		assertThat(args.takesItems(null)).isEqualByComparingTo("10");
		verify(mock).takesItems(List.of());
		verify(mock).takesItems(isNull());
	}

	@Test
	@DisplayName("a nested table of text, a VARRAY of numbers, by their values, and a nested table of time zones by"
			+ " the instants")
	void collections_of_scalars() {
		matches(Args::takesTags, List.of("fragile", "d'agua"), List.of("fragile", "d'aguA"), List.of("d'agua", "fragile"));
		mocks.end();
		mocks.begin();
		matches(Args::takesCodes, List.of(new BigDecimal("1.50"), BigDecimal.TEN), List.of(new BigDecimal("1.51"),
				BigDecimal.TEN));
		mocks.end();
		mocks.begin();
		OffsetDateTime departs = OffsetDateTime.of(2017, 4, 5, 10, 20, 30, 0, ZoneOffset.UTC);
		Args mock = mocks.mock(Args.class);
		when(mock.takesStamps(List.of(departs))).thenReturn(BigDecimal.ONE);
		assertThat(args.takesStamps(List.of(departs.withOffsetSameInstant(ZoneOffset.ofHours(-3)))))
				.isEqualByComparingTo("1");
		verify(mock).takesStamps(List.of(departs));
	}

	@Test
	@DisplayName("a collection of collections, each one in order")
	void collection_of_collections() {
		matches(Args::takesMatrix, List.of(List.of("a", "b"), List.of("c")),
				List.of(List.of("a"), List.of("b", "c")),
				List.of(List.of("c"), List.of("a", "b")),
				List.of(List.of("a", "b"), List.of()));
	}

	@Test
	@DisplayName("a nested table with a gap, from PL/SQL, matches its elements as Java reads them")
	void sparse_from_plsql() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItems(List.of(SP, new Item(3L, "RJ")))).thenReturn(BigDecimal.ONE);

		assertThat(PlsqlPackages.create(Calls.class, dataSource).sparseItemsFromPlsql()).isEqualByComparingTo("1");
		verify(mock).takesItems(List.of(SP, new Item(3L, "RJ")));
	}

	@Test
	@DisplayName("a failed verify shows a nested object and its collections, and a collection argument, by value")
	void failure_shows_them() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesShipment(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesItems(any())).thenReturn(BigDecimal.ONE);
		args.takesShipment(shipment(SP, List.of(CE), List.of("fragile"), List.of(BigDecimal.TEN)));
		args.takesItems(Arrays.asList(SP, null));

		assertThatThrownBy(() -> verify(mock).takesShipment(shipment(CE, null, null, null)))
				.hasMessageEndingWith("in order:\n  1. ({\"CODE\":\"S1\",\"ITEM\":{\"ID\":1,\"UF\":\"SP\"},"
						+ "\"ITEMS\":[{\"ID\":2,\"UF\":\"CE\"}],\"TAGS\":[\"fragile\"],\"CODES\":[10]})");
		assertThatThrownBy(() -> verify(mock).takesItems(List.of()))
				.hasMessageEndingWith("in order:\n  1. ([{\"ID\":1,\"UF\":\"SP\"},null])");
	}
}
