package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.eqIgnoringFields;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * {@code eqIgnoringFields(value, fields...)} (#322): an object type, a record, a {@code %ROWTYPE} or a collection
 * matched by value but for the fields named, in a stub and in {@code verify}, as a call from PL/SQL fills what a test
 * cannot predict. The fields are the Java ones, as AssertJ's recursive comparison names them: nested with a dot, and
 * through a collection to each of its elements. A field that does not exist is refused, rather than ignored as
 * Mockito's {@code refEq} does, so that a typo cannot loosen a test.
 */
class MatchIgnoringFieldsTest {

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesItem(Item pItem);

		BigDecimal takesItemAndUf(Item pItem, String pUf);

		BigDecimal takesEvent(Event pEvent);

		BigDecimal takesShipment(Shipment pShipment);

		BigDecimal takesItems(List<Item> pItems);

		BigDecimal takesTags(List<String> pTags);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface RenamedArgs {
		BigDecimal takesEvent(RenamedEvent pEvent);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_CALLS")
	interface Calls {
		BigDecimal eventFromPlsql(BigDecimal pId);

		BigDecimal shipmentFromPlsql(String pCode);
	}

	@PlsqlPackage("FREIGHT_RECORD_ARGS")
	interface RecordArgs {
		BigDecimal takesQuote(Quote pQuote);

		BigDecimal takesRow(Item pRow);
	}

	@PlsqlPackage("FREIGHT_RECORD_CALLS")
	interface RecordCalls {
		BigDecimal quoteFromPlsql(String pUf, BigDecimal pValue);
	}

	/** FREIGHT_ITEM_T, and FREIGHT_ITEM%ROWTYPE. */
	record Item(Long id, String uf) {
	}

	/** FREIGHT_EVENT_T. */
	record Event(Long id, LocalDateTime happened, LocalDateTime stampedAt) {
	}

	/** FREIGHT_EVENT_T, its STAMPED_AT under another name. */
	record RenamedEvent(Long id, LocalDateTime happened, @PlsqlAttr("STAMPED_AT") LocalDateTime loggedAt) {
	}

	/** FREIGHT_SHIPMENT_T. */
	record Shipment(String code, Item item, List<Item> items, List<String> tags, List<BigDecimal> codes) {
	}

	/** FREIGHT_RECORDS.QUOTE_T. */
	record Quote(BigDecimal value, String uf) {
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;
	private Calls calls;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(Args.class, dataSource);
		calls = PlsqlPackages.create(Calls.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	private static void noStubMatches(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
	}

	@Test
	@DisplayName("an object type from PL/SQL, the moment of the call ignored, and every other attribute compared")
	void at_the_top_from_plsql() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesEvent(eqIgnoringFields(new Event(7L, null, null), "happened", "stampedAt")))
				.thenReturn(BigDecimal.ONE);

		assertThat(calls.eventFromPlsql(new BigDecimal("7"))).isEqualByComparingTo("1");
		noStubMatches(() -> calls.eventFromPlsql(new BigDecimal("8")));
		verify(mock).takesEvent(eqIgnoringFields(new Event(7L, null, null), "happened", "stampedAt"));
		verify(mock).takesEvent(eqIgnoringFields(new Event(8L, LocalDateTime.of(2000, 1, 1, 0, 0), null), "happened",
				"stampedAt"));
		verify(mock, never()).takesEvent(eqIgnoringFields(new Event(9L, null, null), "happened", "stampedAt"));
		verify(mock, never()).takesEvent(eqIgnoringFields(new Event(7L, null, null), "happened"));
	}

	@Test
	@DisplayName("a field the class maps to an attribute of another name, with @PlsqlAttr, by its Java name")
	void a_field_renamed() {
		RenamedArgs mock = mocks.mock(RenamedArgs.class);
		when(mock.takesEvent(eqIgnoringFields(new RenamedEvent(7L, null, null), "happened", "loggedAt")))
				.thenReturn(BigDecimal.ONE);

		assertThat(calls.eventFromPlsql(new BigDecimal("7"))).isEqualByComparingTo("1");
		verify(mock).takesEvent(eqIgnoringFields(new RenamedEvent(7L, null, null), "happened", "loggedAt"));
	}

	@Test
	@DisplayName("nested, with a dot, and through a collection to each of its elements; the rest compared, the order of"
			+ " the elements and their number included")
	void nested_and_in_a_collection() {
		Args mock = mocks.mock(Args.class);
		Shipment expected = new Shipment("S1", new Item(1L, null), List.of(new Item(1L, null), new Item(2L, null)),
				null, List.of(BigDecimal.ONE, new BigDecimal("2")));
		when(mock.takesShipment(eqIgnoringFields(expected, "item.uf", "items.uf", "tags"))).thenReturn(BigDecimal.ONE);

		assertThat(calls.shipmentFromPlsql("S1")).isEqualByComparingTo("1");
		noStubMatches(() -> calls.shipmentFromPlsql("S2"));
		noStubMatches(() -> args.takesShipment(new Shipment("S1", new Item(1L, "SP"), List.of(new Item(2L, "SP"),
				new Item(1L, "SP")), null, List.of(BigDecimal.ONE, new BigDecimal("2")))));
		noStubMatches(() -> args.takesShipment(new Shipment("S1", new Item(1L, "SP"), List.of(new Item(1L, "SP")),
				null, List.of(BigDecimal.ONE, new BigDecimal("2")))));
		verify(mock).takesShipment(eqIgnoringFields(expected, "item.uf", "items.uf", "tags"));
		verify(mock, never()).takesShipment(eqIgnoringFields(expected, "item.uf", "items.uf"));
		verify(mock, PlsqlMocks.times(4)).takesShipment(eqIgnoringFields(expected, "code", "item", "items", "tags"));
	}

	@Test
	@DisplayName("a collection argument, each of its elements but for the field")
	void a_collection() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItems(eqIgnoringFields(List.of(new Item(1L, null), new Item(2L, null)), "uf")))
				.thenReturn(BigDecimal.ONE);

		assertThat(args.takesItems(List.of(new Item(1L, "SP"), new Item(2L, "CE")))).isEqualByComparingTo("1");
		assertThat(args.takesItems(Arrays.asList(new Item(1L, null), new Item(2L, "RJ")))).isEqualByComparingTo("1");
		noStubMatches(() -> args.takesItems(List.of(new Item(2L, "SP"), new Item(1L, "CE"))));
		noStubMatches(() -> args.takesItems(Arrays.asList(new Item(1L, "SP"), null)));
		verify(mock, PlsqlMocks.times(2)).takesItems(eqIgnoringFields(List.of(new Item(1L, "XX"), new Item(2L, "YY")),
				"uf"));
	}

	@Test
	@DisplayName("a record of a package and a %ROWTYPE, from PL/SQL and from Java")
	void a_record_and_a_rowtype() {
		RecordArgs mock = mocks.mock(RecordArgs.class);
		when(mock.takesQuote(eqIgnoringFields(new Quote(null, "SP"), "value"))).thenReturn(BigDecimal.ONE);
		when(mock.takesRow(eqIgnoringFields(new Item(1L, null), "uf"))).thenReturn(BigDecimal.TEN);
		RecordCalls recordCalls = PlsqlPackages.create(RecordCalls.class, dataSource);
		RecordArgs recordArgs = PlsqlPackages.create(RecordArgs.class, dataSource);

		assertThat(recordCalls.quoteFromPlsql("SP", new BigDecimal("12.5"))).isEqualByComparingTo("1");
		noStubMatches(() -> recordCalls.quoteFromPlsql("CE", new BigDecimal("12.5")));
		assertThat(recordArgs.takesRow(new Item(1L, "SP"))).isEqualByComparingTo("10");
		noStubMatches(() -> recordArgs.takesRow(new Item(2L, "SP")));
		verify(mock).takesQuote(eqIgnoringFields(new Quote(BigDecimal.ONE, "SP"), "value"));
		verify(mock).takesRow(eqIgnoringFields(new Item(1L, "CE"), "uf"));
	}

	@Test
	@DisplayName("a text beyond ASCII, which the function that leaves the fields out reads whole on every character set,"
			+ " in a stub and in verify, by value too (#345)")
	void a_text_beyond_ascii() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(eqIgnoringFields(new Item(null, "ç"), "id"))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesItem(new Item(1L, "ç"))).isEqualByComparingTo("1");
		noStubMatches(() -> args.takesItem(new Item(2L, "c")));
		verify(mock).takesItem(eqIgnoringFields(new Item(null, "ç"), "id"));
		verify(mock).takesItem(eqIgnoringFields(new Item(null, "c"), "id"));
		verify(mock, never()).takesItem(eqIgnoringFields(new Item(null, "ã"), "id"));
		verify(mock).takesItem(new Item(1L, "ç"));
		verify(mock, never()).takesItem(new Item(1L, "c"));
	}

	@Test
	@DisplayName("beside another argument, which takes a matcher too, as with any matcher")
	void beside_another_argument() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItemAndUf(eqIgnoringFields(new Item(1L, null), "uf"), eq("SP"))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesItemAndUf(new Item(1L, "CE"), "SP")).isEqualByComparingTo("1");
		noStubMatches(() -> args.takesItemAndUf(new Item(1L, "CE"), "CE"));
		verify(mock).takesItemAndUf(eqIgnoringFields(new Item(1L, null), "uf"), eq("SP"));
		verify(mock, never()).takesItemAndUf(eqIgnoringFields(new Item(1L, null), "uf"), eq("RJ"));
	}

	@Test
	@DisplayName("a field that does not exist, or a path through one that holds no fields, is refused, naming the"
			+ " fields there are, in a stub and in verify")
	void a_field_that_does_not_exist() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesItem(eqIgnoringFields(new Item(1L, null), "state")))
				.thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("eqIgnoringFields")
				.hasMessageContaining("\"state\"")
				.hasMessageContaining("Item has no field state")
				.hasMessageContaining("id, uf");
		assertThatThrownBy(() -> when(mock.takesShipment(eqIgnoringFields(new Shipment("S1", null, null, null, null),
				"item.state"))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Item has no field state");
		assertThatThrownBy(() -> when(mock.takesShipment(eqIgnoringFields(new Shipment("S1", null, null, null, null),
				"code.length"))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("code holds no fields");
		when(mock.takesItem(any())).thenReturn(BigDecimal.ONE);
		assertThatThrownBy(() -> verify(mock).takesItem(eqIgnoringFields(new Item(1L, null), "state")))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Item has no field state");
	}

	@Test
	@DisplayName("a parameter that is not an object type, a record or a collection of them, or a null value, is"
			+ " refused: it has no fields to ignore")
	void not_a_composite() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesItemAndUf(any(), eqIgnoringFields("SP", "length")))
				.thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_UF is of VARCHAR2")
				.hasMessageContaining("eqIgnoringFields() matches an object type, a record or a collection of them");
		assertThatThrownBy(() -> when(mock.takesTags(eqIgnoringFields(List.of("x"), "length")))
				.thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("the elements of P_TAGS hold no fields");
		assertThatThrownBy(() -> eqIgnoringFields(null, "uf"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("isNull()");
	}

	@Test
	@DisplayName("a failed verify shows the matcher with the fields it ignores, and the calls whole")
	void failure_shows_it() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(any())).thenReturn(BigDecimal.ONE);
		args.takesItem(new Item(1L, "SP"));

		assertThatThrownBy(() -> verify(mock).takesItem(eqIgnoringFields(new Item(2L, null), "uf")))
				.hasMessageContaining("TAKES_ITEM(eqIgnoringFields(Item[id=2, uf=null], \"uf\")) was expected 1 time")
				.hasMessageEndingWith("in order:\n  1. ({\"ID\":1,\"UF\":\"SP\"})");
	}
}
