package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.doThrow;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static io.github.rponte.penitent.mock.PredefinedError.NO_DATA_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Mocks against a real Oracle: a stubbed routine answers as stubbed, in Java and in PL/SQL that calls it, while
 * everything else in its package, and everything outside the test's edition, stays real.
 */
class PlsqlMocksTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);

		BigDecimal calculate(BigDecimal pWeight);

		void quote(String pUf, PlsqlOut<BigDecimal> pValue);

		String label(LocalDate pDay);

		String realOne();

		BigDecimal total(String pOrigin, String pDestination);

		BigDecimal weigh(List<FreightItem> pItems, String pOrigin);

		void register(FreightItem pItem);

		String describe(FreightItem pRow);

		FreightItem find(BigDecimal pId);

		BigDecimal countRows(List<FreightItem> pRows);

		List<FreightItem> rowsOf(BigDecimal pCount);

		String describeRegion(Region pRegion);
	}

	/** A row of PENITENT_IT_MOCKS_REGISTRY.REGION, a table of a schema without editions. */
	record Region(Long id, String uf) {
	}

	/** FREIGHT_ITEM_T, and a row of FREIGHT_ITEM. */
	record FreightItem(Long id, String uf) {
	}

	@PlsqlPackage("CHECKOUT")
	interface Checkout {
		BigDecimal total(String pOrigin, String pDestination);
	}

	@PlsqlPackage("WRAPPED_ONE")
	interface WrappedOne {
		BigDecimal secret();
	}

	private static DataSource pool;
	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Freights freights;
	private Checkout checkout;
	private Freights realFreights;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		freights = PlsqlPackages.create(Freights.class, dataSource);
		checkout = PlsqlPackages.create(Checkout.class, dataSource);
		realFreights = PlsqlPackages.create(Freights.class, pool);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stubbed function returns the stubbed value")
	void returns() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
	}

	@Test
	@DisplayName("a stub can raise an application error, which arrives as a PlsqlRoutineRaisedException")
	void raises_application_error() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "XX")).thenThrow(-20200, "Cannot calculate freight to XX");

		assertThatThrownBy(() -> freights.calculate("SP", "XX"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> {
					assertThat(e.getCode()).isEqualTo(20200);
					assertThat(e.getReason()).isEqualTo("Cannot calculate freight to XX");
				});
	}

	@Test
	@DisplayName("a stub can raise a predefined exception, by name")
	void raises_predefined_exception() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "XX")).thenRaise(NO_DATA_FOUND);

		assertThatThrownBy(() -> freights.calculate("SP", "XX"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(1403));
	}

	@Test
	@DisplayName("a call that no stub matches fails, naming the routine (strict)")
	void strict() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThatThrownBy(() -> freights.calculate("RJ", "BA"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> {
					assertThat(e.getCode()).isEqualTo(20999);
					assertThat(e.getReason()).contains("FREIGHTS.CALCULATE").contains("no stub matches");
				});
	}

	@Test
	@DisplayName("matchers: any, eq and isNull, with the last stub that matches winning, as in Mockito")
	void matchers() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate(eq("SP"), any())).thenReturn(new BigDecimal("2"));
		when(mock.calculate(eq("SP"), isNull())).thenReturn(new BigDecimal("1"));

		assertThat(freights.calculate("SP", null)).isEqualByComparingTo("1");
		assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("2");
	}

	@Test
	@DisplayName("a second stub of the same arguments replaces the first, as in Mockito")
	void same_arguments_twice() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));
		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("31.00"));

		assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("31.00");
	}

	@Test
	@DisplayName("stubs of different arguments of the same routine hold together, each for its own arguments")
	void different_arguments() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));
		when(mock.calculate("RJ", "BA")).thenReturn(new BigDecimal("31.00"));

		assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
		assertThat(freights.calculate("RJ", "BA")).isEqualByComparingTo("31.00");
	}

	@Test
	@DisplayName("then... twice on the same stubbing: the last answer given wins, and the other stubs stay")
	void same_stubbing_twice() {
		Freights mock = mocks.mock(Freights.class);

		PlsqlMocks.Stubbing<BigDecimal> stubbing = when(mock.calculate("SP", "CE"));
		stubbing.thenReturn(new BigDecimal("24.90"));
		stubbing.thenThrow(-20200, "no freight");

		assertThatThrownBy(() -> freights.calculate("SP", "CE"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20200));
		when(mock.calculate("RJ", "BA")).thenReturn(BigDecimal.ONE);
		assertThat(freights.calculate("RJ", "BA")).as("the other stubs, untouched").isEqualByComparingTo("1");
	}

	@Test
	@DisplayName("a call that mixes matchers and plain values is refused, as Mockito does")
	void mixed_matchers() {
		Freights mock = mocks.mock(Freights.class);

		assertThatThrownBy(() -> when(mock.calculate("SP", any())))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("eq(");
	}

	@Test
	@DisplayName("a procedure sets its stubbed OUT and returns")
	void out_parameter() {
		Freights mock = mocks.mock(Freights.class);

		doNothing().when(mock).quote(eq("CE"), out(new BigDecimal("99.99")));

		PlsqlOut<BigDecimal> value = new PlsqlOut<>();
		freights.quote("CE", value);
		assertThat(value.get()).isEqualByComparingTo("99.99");
	}

	@Test
	@DisplayName("a date argument is matched by its value")
	void date_argument() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.label(LocalDate.of(2026, 11, 11))).thenReturn("stubbed");

		assertThat(freights.label(LocalDate.of(2026, 11, 11))).isEqualTo("stubbed");
	}

	@Test
	@DisplayName("everything else in the package stays real: the overload, the private function, the other routines")
	void the_rest_stays_real() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThat(freights.calculate(BigDecimal.TEN)).isEqualByComparingTo("20");
		assertThat(freights.realOne()).isEqualTo("REAL");
		PlsqlOut<BigDecimal> value = new PlsqlOut<>();
		freights.quote("CE", value);
		assertThat(value.get()).as("quote uses the private base_rate").isEqualByComparingTo("50");
	}

	@Test
	@DisplayName("PL/SQL that calls the stubbed routine sees the mock")
	void plsql_caller() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThat(checkout.total("SP", "CE")).isEqualByComparingTo("124.90");
	}

	@Test
	@DisplayName("a real routine that calls a stubbed one of the same package gets the mock")
	void same_package_caller() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThat(freights.total("SP", "CE")).isEqualByComparingTo("124.90");
	}

	@Test
	@DisplayName("a stubbed routine no longer runs its real code, so what that code called is not called by it")
	void stubbed_routine_runs_no_real_code() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate(any(), any())).thenReturn(new BigDecimal("24.90"));

		when(mock.total("SP", "CE")).thenReturn(new BigDecimal("1"));
		freights.total("SP", "CE");

		verify(mock).total("SP", "CE");
		verify(mock, never()).calculate(any(), any());
	}

	@Test
	@DisplayName("verify of a routine with no stub in this test is refused: only stubbed routines record their calls")
	void verify_without_stub() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.total("SP", "CE")).thenReturn(new BigDecimal("1"));

		assertThatThrownBy(() -> verify(mock, never()).calculate(any(), any()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("FREIGHTS.CALCULATE")
				.hasMessageContaining("no stub");
	}

	@Test
	@DisplayName("outside the test's edition, the routine stays real at the same moment")
	void real_outside_the_edition() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		assertThat(realFreights.calculate("SP", "CE")).isEqualByComparingTo("75");
	}

	@Test
	@DisplayName("verify counts the calls made in this test, from Java and from PL/SQL, by their arguments")
	void verifies() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate(any(), any())).thenReturn(new BigDecimal("24.90"));

		freights.calculate("SP", "CE");
		checkout.total("SP", "CE");
		freights.calculate("SP", null);

		verify(mock, times(2)).calculate("SP", "CE");
		verify(mock).calculate(eq("SP"), isNull());
		verify(mock, times(3)).calculate(any(), any());
		verify(mock, never()).calculate("RJ", "BA");
		assertThatThrownBy(() -> verify(mock).calculate("SP", "CE"))
				.isInstanceOf(AssertionError.class)
				.hasMessageContaining("FREIGHTS.CALCULATE")
				.hasMessageContaining("1 time")
				.hasMessageContaining("2 times");
	}

	@Test
	@DisplayName("a wrapped package body cannot be parsed, and is refused with a clear message")
	void wrapped_body() {
		WrappedOne mock = mocks.mock(WrappedOne.class);

		assertThatThrownBy(() -> when(mock.secret()).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("WRAPPED_ONE")
				.hasMessageContaining("wrapped");
	}

	@Test
	@DisplayName("a routine that takes a collection of an object type: any() on it, a value on the rest, and the stub answers")
	void collection_parameter() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.weigh(any(), eq("SP"))).thenReturn(new BigDecimal("7"));

		assertThat(freights.weigh(List.of(new FreightItem(1L, "SP")), "SP")).isEqualByComparingTo("7");
		verify(mock).weigh(any(), eq("SP"));
	}

	@Test
	@DisplayName("a procedure that takes an object type: thenThrow, and verify with any()")
	void object_parameter() {
		Freights mock = mocks.mock(Freights.class);

		doThrow(-20300, "not registered").when(mock).register(any());

		assertThatThrownBy(() -> freights.register(new FreightItem(1L, "SP")))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20300));
		verify(mock).register(any());
	}

	@Test
	@DisplayName("a routine that takes a %ROWTYPE record: its stub compiles, with any() on it")
	void record_parameter() {
		Freights mock = mocks.mock(Freights.class);

		assertThatCode(() -> when(mock.describe(any())).thenReturn("stubbed")).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("in the test's edition, a real routine takes a %ROWTYPE record")
	void record_argument_in_the_edition() {
		assertThat(freights.describe(new FreightItem(7L, "SP"))).isEqualTo("7/SP");
	}

	@Test
	@DisplayName("in the test's edition, a stubbed routine that takes a %ROWTYPE record answers as stubbed")
	void record_argument_of_a_stub() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.describe(any())).thenReturn("stubbed");

		assertThat(freights.describe(new FreightItem(7L, "SP"))).isEqualTo("stubbed");
	}

	@Test
	@DisplayName("in the test's edition, a real routine gives back a %ROWTYPE record")
	void record_returned_in_the_edition() {
		assertThat(freights.find(new BigDecimal("9"))).isEqualTo(new FreightItem(9L, "CE"));
	}

	@Test
	@DisplayName("in the test's edition, a collection of %ROWTYPE records goes in and comes back")
	void record_collection_in_the_edition() {
		assertThat(freights.countRows(List.of(new FreightItem(1L, "SP"), new FreightItem(2L, "CE"))))
				.isEqualByComparingTo("2");
		assertThat(freights.rowsOf(new BigDecimal("2")))
				.containsExactly(new FreightItem(1L, "SP"), new FreightItem(2L, "SP"));
	}

	@Test
	@DisplayName("a %ROWTYPE record works again in the next test's edition, and nothing of it is left after the mocks end")
	void record_in_the_next_edition() throws Exception {
		assertThat(freights.describe(new FreightItem(1L, "SP"))).isEqualTo("1/SP");
		mocks.end();
		assertThat(helperPackages()).isZero();

		mocks.begin();
		assertThat(freights.describe(new FreightItem(2L, "CE"))).isEqualTo("2/CE");
		assertThat(realFreights.describe(new FreightItem(3L, "SP"))).isEqualTo("3/SP");
	}

	@Test
	@DisplayName("in the test's edition, a %ROWTYPE record of a table of a schema without editions binds, and nothing is"
			+ " created in that schema")
	void record_of_a_schema_without_editions() throws Exception {
		assertThat(freights.describeRegion(new Region(4L, "CE"))).isEqualTo("4/CE");
		try (java.sql.Connection connection = pool.getConnection();
				java.sql.Statement statement = connection.createStatement();
				java.sql.ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM ALL_OBJECTS WHERE OWNER = '"
						+ TestDatabase.REGISTRY + "' AND OBJECT_TYPE = 'PACKAGE'")) {
			rows.next();
			assertThat(rows.getInt(1)).as("packages in " + TestDatabase.REGISTRY).isZero();
		}
	}

	/** The packages the mocks create for %ROWTYPE records, as the default edition sees them. */
	private static int helperPackages() throws Exception {
		try (java.sql.Connection connection = pool.getConnection();
				java.sql.Statement statement = connection.createStatement();
				java.sql.ResultSet rows = statement.executeQuery(
						"SELECT COUNT(*) FROM ALL_OBJECTS WHERE OBJECT_NAME LIKE 'PENITENT\\_ROW\\_%' ESCAPE '\\'")) {
			rows.next();
			return rows.getInt(1);
		}
	}

	@Test
	@DisplayName("a value, or isNull(), for a parameter of a record is refused, with any() as the way; an object"
			+ " type's and a collection's are matched, as MatchCompositeArgumentsTest shows")
	void composite_parameter_matched_by_value() {
		Freights mock = mocks.mock(Freights.class);

		assertThatThrownBy(() -> when(mock.describe(new FreightItem(1L, "SP"))).thenReturn("1/SP"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_ROW")
				.hasMessageContaining("any()");
		assertThatThrownBy(() -> when(mock.describe(isNull())).thenReturn("1/SP"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_ROW");
		when(mock.weigh(isNull(), eq("SP"))).thenReturn(BigDecimal.ONE);
	}

	@Test
	@DisplayName("a stub can return null")
	void returns_null() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.calculate("SP", "CE")).thenReturn(null);

		assertThat(freights.calculate("SP", "CE")).isNull();
	}
}
