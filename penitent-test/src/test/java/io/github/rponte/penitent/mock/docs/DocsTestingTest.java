package io.github.rponte.penitent.mock.docs;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.doThrow;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.eqIgnoringFields;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static io.github.rponte.penitent.mock.PredefinedError.NO_DATA_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.mock.PlsqlMocks;
import io.github.rponte.penitent.mock.TestDatabase;
import io.github.rponte.penitent.mock.TestKit;
import io.github.rponte.penitent.mock.UsesSpring;

/**
 * The examples of docs/testing.md, run against Oracle: each region is a block of the page. The examples that are a
 * whole test class, such as the Spring ones, are classes of this package, run here through JUnit's test kit.
 */
class DocsTestingTest {

	static DataSource pool;
	static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
	}

	@Test
	@DisplayName("testing.md: calling the real routine")
	void real_routine() {
		DataSource dataSource = pool;
		// snippet: testing/real-call
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);

		BigDecimal freight = freights.calculate("SP", "CE");

		// what the real PL/SQL computes: the rate of CE, 50, times 1.5
		assertThat(freight).isEqualByComparingTo("75.00");
		// end-snippet
	}

	@UsesSpring
	@Test
	@DisplayName("testing.md: arrange, act, assert, rolled back by Spring")
	void arrange_act_assert() {
		TestKit.run(FreightReportTest.class).assertStatistics(stats -> stats.started(1).succeeded(1));

		assertThat(new JdbcTemplate(pool).queryForObject(
				"SELECT COUNT(*) FROM FREIGHT_ITEM WHERE ID IN (7001, 7002)", Integer.class))
				.as("rolled back").isZero();
	}

	@UsesSpring
	@Test
	@DisplayName("testing.md: the first mock, with Spring")
	void first_mock() {
		TestKit.run(CheckoutServiceTest.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	@Test
	@DisplayName("testing.md: prepare, on a disposable database")
	void prepare() {
		DataSource admin = TestDatabase.adminPool();
		DataSource pool = DocsTestingTest.pool;
		String schema = "PENITENT_IT_MOCKS";
		// snippet: testing/prepare
		// admin: a DBA's DataSource; pool: the DataSource of the schema that owns the packages; schema: its name
		PlsqlMocks.prepare(admin, pool, schema);
		// end-snippet
	}

	@UsesSpring
	@Test
	@DisplayName("testing.md: the @PlsqlMockScript example")
	void script_annotation_example() {
		TestKit.run(FreightItemsTest.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	@Test
	@DisplayName("testing.md: the JUnit 5 example")
	void junit_example() {
		TestKit.run(CheckoutTest.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	@Test
	@DisplayName("testing.md: mocks without JUnit's extension")
	void without_extension() {
		DataSource pool = DocsTestingTest.pool;
		// snippet: testing/without-extension
		// the DataSource the application uses in tests, wrapped
		DataSource dataSource = PlsqlMocks.wrap(pool);
		CheckoutService checkout = new CheckoutService(PlsqlPackages.create(Freights.class, dataSource));

		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
		    // begins the test: from here, stubs can be made
		    mocks.begin();

		    // arrange
		    Freights freights = mocks.mock(Freights.class);
		    when(freights.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		    // act
		    BigDecimal total = checkout.total(new BigDecimal("100.00"), "SP", "CE");

		    // assert
		    assertThat(total).isEqualByComparingTo("124.90");
		}
		// end-snippet
	}

	// snippet: testing/standalone-interface
	@PlsqlSchema
	public interface Taxes {

	    // CREATE FUNCTION tax_rate(p_uf VARCHAR2) RETURN NUMBER, outside any package
	    BigDecimal taxRate(String pUf);
	}
	// end-snippet

	// snippet: testing/composite-interface
	@PlsqlPackage("FREIGHTS")
	public interface FreightItems {

	    // FUNCTION items_of(p_uf VARCHAR2) RETURN freight_item_list_t
	    List<FreightItem> itemsOf(String pUf);

	    // FUNCTION weigh(p_items freight_item_list_t, p_origin VARCHAR2) RETURN NUMBER
	    BigDecimal weigh(List<FreightItem> pItems, String pOrigin);

	    // PROCEDURE register(p_item freight_item_t)
	    void register(FreightItem pItem);
	}

	// FREIGHT_ITEM_T: id NUMBER, uf VARCHAR2(2)
	public record FreightItem(Long id, String uf) {
	}
	// end-snippet

	// snippet: testing/record-interface
	@PlsqlPackage("FREIGHTS")
	public interface FreightRows {

	    // FUNCTION find(p_id NUMBER) RETURN freight_item%ROWTYPE
	    FreightItem find(BigDecimal pId);
	}
	// end-snippet

	/** The stubbing examples, each in a test of its own. */
	@Nested
	class Stubbing {

		private PlsqlMocks mocks;
		private Freights freights;
		private Freights application;

		@BeforeEach
		void begin() {
			mocks = PlsqlMocks.on(dataSource);
			mocks.begin();
			freights = mocks.mock(Freights.class);
			application = PlsqlPackages.create(Freights.class, dataSource);
		}

		@AfterEach
		void end() {
			mocks.end();
		}

		@Test
		@DisplayName("testing.md: errors")
		void errors() {
			// snippet: testing/errors
			when(freights.calculate("SP", "XX")).thenThrow(-20200, "Cannot calculate freight to XX");
			when(freights.calculate("SP", "AM")).thenRaise(NO_DATA_FOUND);
			// end-snippet

			assertThatThrownBy(() -> application.calculate("SP", "XX")).isInstanceOfSatisfying(
					PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20200));
			assertThatThrownBy(() -> application.calculate("SP", "AM")).isInstanceOfSatisfying(
					PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(1403));
		}

		@Test
		@DisplayName("testing.md: a stub that returns a collection of object types")
		void composite() {
			FreightItems freightItems = mocks.mock(FreightItems.class);

			// snippet: testing/composite-stub
			when(freightItems.itemsOf("SP")).thenReturn(List.of(new FreightItem(1L, "SP"), new FreightItem(2L, "CE")));
			// end-snippet

			assertThat(PlsqlPackages.create(FreightItems.class, dataSource).itemsOf("SP"))
					.containsExactly(new FreightItem(1L, "SP"), new FreightItem(2L, "CE"));
		}

		@Test
		@DisplayName("testing.md: an object type and a collection matched by value")
		void composite_by_value() {
			FreightItems freightItems = mocks.mock(FreightItems.class);
			FreightItems application = PlsqlPackages.create(FreightItems.class, dataSource);

			// snippet: testing/composite-match
			when(freightItems.weigh(List.of(new FreightItem(1L, "SP")), "SP")).thenReturn(new BigDecimal("12.5"));
			doNothing().when(freightItems).register(any());
			// end-snippet

			assertThat(application.weigh(List.of(new FreightItem(1L, "SP")), "SP")).isEqualByComparingTo("12.5");
			application.register(new FreightItem(1L, "SP"));

			// snippet: testing/composite-verify
			verify(freightItems).register(new FreightItem(1L, "SP"));
			verify(freightItems, never()).register(new FreightItem(1L, "CE"));
			// end-snippet

			// snippet: testing/composite-ignoring-fields
			// the id comes from a sequence: only the UF is compared
			verify(freightItems).register(eqIgnoringFields(new FreightItem(null, "SP"), "id"));
			// end-snippet
		}

		@Test
		@DisplayName("testing.md: a stub that returns a %ROWTYPE")
		void record() {
			FreightRows freightRows = mocks.mock(FreightRows.class);

			// snippet: testing/record-stub
			when(freightRows.find(BigDecimal.ONE)).thenReturn(new FreightItem(1L, "SP"));
			// end-snippet

			// the real routine answers 'CE'
			assertThat(PlsqlPackages.create(FreightRows.class, dataSource).find(BigDecimal.ONE))
					.isEqualTo(new FreightItem(1L, "SP"));
		}

		@UsesSpring
		@Test
		@DisplayName("testing.md: a view replaced by a script in the test's edition")
		void script() {
			// snippet: testing/apply-script
			mocks.applyScript("/mocks/freight-items-v.sql");
			// end-snippet

			assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM freight_items_v WHERE uf = 'SP'",
					Integer.class)).isEqualTo(2);
		}

		@Test
		@DisplayName("testing.md: a stub of a standalone function")
		void standalone() {
			Taxes taxes = mocks.mock(Taxes.class);

			// snippet: testing/standalone-stub
			when(taxes.taxRate("SP")).thenReturn(new BigDecimal("0.18"));
			// end-snippet

			assertThat(PlsqlPackages.create(Taxes.class, dataSource).taxRate("SP")).isEqualByComparingTo("0.18");
		}

		@Test
		@DisplayName("testing.md: a procedure with OUT")
		void procedure() {
			// snippet: testing/procedure
			doNothing().when(freights).quote(eq("CE"), out(new BigDecimal("99.99")));
			doThrow(-20200, "No quote for XX").when(freights).quote(eq("XX"), any());
			// end-snippet

			PlsqlOut<BigDecimal> value = new PlsqlOut<>();
			application.quote("CE", value);
			assertThat(value.get()).isEqualByComparingTo("99.99");
			assertThatThrownBy(() -> application.quote("XX", new PlsqlOut<>()))
					.isInstanceOf(PlsqlRoutineRaisedException.class).hasMessageContaining("No quote for XX");
		}

		@Test
		@DisplayName("testing.md: matchers, the last stub that matches winning")
		void matchers() {
			// snippet: testing/matchers
			when(freights.calculate(eq("SP"), any())).thenReturn(new BigDecimal("10.00"));
			// the last stub that matches wins: this one, for a null destination
			when(freights.calculate(eq("SP"), isNull())).thenReturn(new BigDecimal("15.00"));
			// end-snippet

			assertThat(application.calculate("SP", "CE")).isEqualByComparingTo("10.00");
			assertThat(application.calculate("SP", null)).isEqualByComparingTo("15.00");
		}

		@Test
		@DisplayName("testing.md: verify")
		void verifies() {
			when(freights.calculate(any(), any())).thenReturn(BigDecimal.ONE);
			application.calculate("SP", "CE");
			application.calculate("SP", "RJ");

			// snippet: testing/verify
			verify(freights).calculate("SP", "CE");
			verify(freights, times(2)).calculate(eq("SP"), any());
			verify(freights, never()).calculate("RJ", "BA");
			// end-snippet
		}
	}

	/** FREIGHT_BATCH keeps the open batch in a variable of its body: a package with state. */
	@PlsqlPackage("FREIGHT_BATCH")
	interface FreightBatch {
		void openBatch(BigDecimal pId);

		BigDecimal addItem(String pUf);

		BigDecimal quote(String pUf);
	}

	/** A package with state, and stubs made before or after the test used it (#57). */
	@Nested
	class StubAfterUse {

		private PlsqlMocks mocks;
		private FreightBatch batch;

		@BeforeEach
		void begin() {
			mocks = PlsqlMocks.on(dataSource);
			mocks.begin();
			batch = mocks.mock(FreightBatch.class);
		}

		@AfterEach
		void end() {
			mocks.end();
		}

		@Test
		@DisplayName("testing.md: the stubs first, then the test acts, in one session")
		void stubs_first() throws SQLException {
			// one session for the whole test, as a test transaction holds one
			try (Connection session = dataSource.getConnection()) {
				FreightBatch freightBatch = PlsqlPackages.using(PlsqlPackages.create(FreightBatch.class, dataSource),
						session);

				// snippet: testing/stubs-first
				// arrange: every stub of the package first, those for later in the test included
				when(batch.quote("SP")).thenReturn(new BigDecimal("24.90"));
				when(batch.quote("CE")).thenReturn(new BigDecimal("31.50"));

				// act: the package keeps the open batch in this session, and no stub is made from here on
				freightBatch.openBatch(new BigDecimal("7"));
				freightBatch.addItem("SP");
				BigDecimal quote = freightBatch.quote("CE");
				// end-snippet

				assertThat(quote).isEqualByComparingTo("31.50");
				assertThat(freightBatch.addItem("CE")).isEqualByComparingTo("7");
			}
		}

		@Test
		@DisplayName("testing.md: a stub made after the session used the package fails its next call, saying why")
		void a_stub_after_use() throws SQLException {
			try (Connection session = dataSource.getConnection()) {
				FreightBatch freightBatch = PlsqlPackages.using(PlsqlPackages.create(FreightBatch.class, dataSource),
						session);
				freightBatch.openBatch(new BigDecimal("7"));

				when(batch.quote("SP")).thenReturn(BigDecimal.TEN);

				assertThatThrownBy(() -> freightBatch.addItem("SP"))
						.satisfies(e -> assertThat(e.getMessage().replace("PENITENT_IT_MOCKS", "SHOP"))
								.contains(page("testing.md#testing/stub-after-use")));
			}
		}
	}

	/** A block of the docs, by its {@code page#name}, as the page shows it. */
	static String page(String ref) {
		String page = ref.substring(0, ref.indexOf('#'));
		String marker = "<!-- snippet: " + ref.substring(ref.indexOf('#') + 1) + " -->";
		try {
			List<String> lines = Files.readAllLines(Path.of("..", "docs", page), StandardCharsets.UTF_8);
			int start = lines.indexOf(marker) + 2;
			int end = lines.subList(start, lines.size()).indexOf("```") + start;
			return String.join("\n", lines.subList(start, end));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
