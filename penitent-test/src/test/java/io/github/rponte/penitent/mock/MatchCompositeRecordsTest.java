package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A record of a package, a {@code %ROWTYPE} and the collections of a package matched by value (#259), as an object
 * type and a collection of the schema are: field by field, element by element and in order. A record is never
 * {@code NULL} in PL/SQL, so {@code isNull()} for one is refused. A routine taking an {@code INDEX BY} cannot be
 * stubbed through a Java interface so far, as the core refuses to send one.
 */
class MatchCompositeRecordsTest {

	@PlsqlPackage("FREIGHT_RECORD_ARGS")
	interface Args {
		BigDecimal takesQuote(Quote pQuote);

		BigDecimal takesLeg(Leg pLeg);

		BigDecimal takesRow(Item pRow);

		BigDecimal takesParcel(Parcel pParcel);

		BigDecimal takesStock(Stock pStock);

		BigDecimal takesQuotes(List<Quote> pQuotes);

		BigDecimal takesQuotesByIndex(List<Quote> pQuotes);

		BigDecimal takesUfs(List<String> pUfs);

		BigDecimal takesRows(List<Item> pRows);

		BigDecimal takesItems(List<Item> pItems);

		BigDecimal takesCodes(List<BigDecimal> pCodes);

		BigDecimal takesCursor(List<Quote> pRows);

		void changesCursor(PlsqlOut<List<Quote>> pRows);
	}

	/** FREIGHT_ITEM%ROWTYPE, in a package that depends on FREIGHT_ALIKE_ITEM, a table of the same columns. */
	@PlsqlPackage("FREIGHT_ALIKE_ARGS")
	interface AlikeArgs {
		BigDecimal takesRow(Item pRow);
	}

	@PlsqlPackage("FREIGHT_RECORD_CALLS")
	interface Calls {
		BigDecimal quoteFromPlsql(String pUf, BigDecimal pValue);
	}

	/** FREIGHT_RECORDS.QUOTE_T. */
	record Quote(BigDecimal value, String uf) {
	}

	/** FREIGHT_RECORDS.LEG_T: a record holding a record. */
	record Leg(String origin, Quote quote) {
	}

	/** FREIGHT_ITEM%ROWTYPE, and FREIGHT_ITEM_T. */
	record Item(Long id, String uf) {
	}

	/** FREIGHT_RECORDS.STOCK_T: a RECORD with a FREIGHT_ITEM%ROWTYPE field (#349). */
	record Stock(Item item, String note) {
	}

	/** FREIGHT_PARCEL%ROWTYPE: a virtual column, and an invisible one, which the record does not have. */
	record Parcel(Long id, BigDecimal weight, BigDecimal doubleWeight) {
	}

	private static final Quote SP = new Quote(BigDecimal.TEN, "SP");
	private static final Quote CE = new Quote(BigDecimal.ONE, "CE");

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

	@Test
	@DisplayName("a record of a package, field by field, a NULL field matching NULL only")
	void a_record() {
		matches(Args::takesQuote, SP, new Quote(BigDecimal.TEN, "CE"), new Quote(BigDecimal.ONE, "SP"),
				new Quote(null, "SP"), new Quote(null, null));
	}

	@Test
	@DisplayName("a record holding a record")
	void a_record_holding_a_record() {
		matches(Args::takesLeg, new Leg("SP", CE), new Leg("SP", SP), new Leg("SP", new Quote(null, null)));
	}

	@Test
	@DisplayName("a record holding a record sent null, which PL/SQL holds as one of NULL fields, matches one so (#368)")
	void a_record_holding_a_null_record() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesLeg(new Leg("SP", null))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesLeg(new Leg("SP", null))).isEqualByComparingTo("1");
		assertThat(args.takesLeg(new Leg("SP", new Quote(null, null)))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> args.takesLeg(new Leg("SP", CE))).isInstanceOfSatisfying(
				PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		verify(mock, times(2)).takesLeg(new Leg("SP", null));
		verify(mock, times(2)).takesLeg(new Leg("SP", new Quote(null, null)));
	}

	@Test
	@DisplayName("a record with a %ROWTYPE field, column by column")
	void a_rowtype_in_a_record() {
		matches(Args::takesStock, new Stock(new Item(1L, "SP"), "n"), new Stock(new Item(1L, "CE"), "n"),
				new Stock(new Item(2L, "SP"), "n"), new Stock(new Item(1L, "SP"), null), new Stock(null, "n"));
	}

	@Test
	@DisplayName("a %ROWTYPE, column by column, a virtual one included and an invisible one left out")
	void a_rowtype() {
		matches(Args::takesRow, new Item(1L, "SP"), new Item(1L, "CE"), new Item(1L, null));
		mocks.end();
		mocks.begin();
		matches(Args::takesParcel, new Parcel(1L, BigDecimal.TEN, new BigDecimal("20")),
				new Parcel(1L, BigDecimal.TEN, null), new Parcel(1L, BigDecimal.ONE, new BigDecimal("20")));
	}

	@Test
	@DisplayName("a %ROWTYPE whose package depends on another table of the same columns, which Oracle 12.2 binds it as")
	void a_rowtype_of_a_table_with_a_twin() {
		AlikeArgs mock = mocks.mock(AlikeArgs.class);
		AlikeArgs alike = PlsqlPackages.create(AlikeArgs.class, dataSource);
		when(mock.takesRow(new Item(1L, "SP"))).thenReturn(BigDecimal.ONE);

		assertThat(alike.takesRow(new Item(1L, "SP"))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> alike.takesRow(new Item(1L, "CE"))).isInstanceOfSatisfying(
				PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		verify(mock).takesRow(new Item(1L, "SP"));
	}

	@Test
	@DisplayName("a nested table of records, and one of %ROWTYPE, in order")
	void collections_of_records() {
		matches(Args::takesQuotes, List.of(SP, CE), List.of(CE, SP), List.of(SP), List.of());
		mocks.end();
		mocks.begin();
		matches(Args::takesRows, List.of(new Item(1L, "SP"), new Item(2L, "CE")), List.of(new Item(1L, "SP")),
				List.of(new Item(1L, "SP"), new Item(2L, null)));
	}

	@Test
	@DisplayName("a routine taking an INDEX BY cannot be stubbed through a Java interface so far, even with any(), as"
			+ " the core refuses to send one")
	void index_by_not_sent() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesUfs(any())).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_UFS of PENITENT_IT_MOCKS.FREIGHT_RECORD_ARGS.TAKES_UFS is INDEX BY");
		assertThatThrownBy(() -> when(mock.takesQuotesByIndex(any())).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is INDEX BY");
	}

	@Test
	@DisplayName("a routine taking a cursor, IN or IN OUT, cannot be stubbed through a Java interface, even with any(),"
			+ " as the core refuses to send one (#358)")
	void cursor_not_sent() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesCursor(any())).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_ROWS of PENITENT_IT_MOCKS.FREIGHT_RECORD_ARGS.TAKES_CURSOR is an IN cursor,"
						+ " which Penitent reads but never sends");
		assertThatThrownBy(() -> doNothing().when(mock).changesCursor(any()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CHANGES_CURSOR is an IN OUT cursor, which Penitent reads but never sends");
	}

	@Test
	@DisplayName("a nested table of a package of object types, and a VARRAY of a package of numbers")
	void package_collections_of_schema_types() {
		matches(Args::takesItems, List.of(new Item(1L, "SP")), List.of(new Item(1L, "CE")), List.of());
		mocks.end();
		mocks.begin();
		matches(Args::takesCodes, List.of(BigDecimal.ONE, BigDecimal.TEN), List.of(BigDecimal.TEN, BigDecimal.ONE));
	}

	@Test
	@DisplayName("a record from PL/SQL is matched by value")
	void from_plsql() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesQuote(SP)).thenReturn(BigDecimal.ONE);

		assertThat(PlsqlPackages.create(Calls.class, dataSource).quoteFromPlsql("SP", BigDecimal.TEN))
				.isEqualByComparingTo("1");
		verify(mock).takesQuote(SP);
		verify(mock, PlsqlMocks.never()).takesQuote(CE);
	}

	@Test
	@DisplayName("isNull() or eq(null) for a record or a %ROWTYPE, which PL/SQL never has NULL, is refused, in a stub"
			+ " and in verify")
	void is_null_refused() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesQuote(isNull())).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_QUOTE is a record, which is never NULL in PL/SQL");
		assertThatThrownBy(() -> when(mock.takesRow(eq(null))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_ROW is a record, which is never NULL in PL/SQL");
		when(mock.takesQuote(any())).thenReturn(BigDecimal.ONE);
		assertThatThrownBy(() -> verify(mock).takesQuote(isNull()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_QUOTE is a record, which is never NULL in PL/SQL");
	}

	@Test
	@DisplayName("a failed verify shows a record by its fields")
	void failure_shows_them() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesLeg(any())).thenReturn(BigDecimal.ONE);
		args.takesLeg(new Leg("SP", CE));

		assertThatThrownBy(() -> verify(mock).takesLeg(new Leg("RJ", CE)))
				.hasMessageEndingWith("in order:\n  1. ({\"ORIGIN\":\"SP\",\"QUOTE\":{\"UF\":\"CE\",\"VALUE\":1}})");
	}
}
