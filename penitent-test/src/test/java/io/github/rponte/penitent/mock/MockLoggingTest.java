package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;

/**
 * The log of the mocks, under {@code io.github.rponte.penitent.mock}: the edition of each test at DEBUG, each stub and
 * each verify at DEBUG, the PL/SQL generated at TRACE, what is out of the ordinary at WARN, and nothing at INFO.
 */
class MockLoggingTest {

	private static final String MOCK = "io.github.rponte.penitent.mock";

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);

		String describe(FreightItem pRow);

		String describeRegion(Region pRegion);
	}

	/** The same routine, through a block that writes the table's name as people do, in lowercase. */
	interface Blocks {
		@PlsqlBlock("BEGIN :result := freights.describe(:row); END;")
		String describe(@PlsqlType("freight_item%ROWTYPE") FreightItem row);
	}

	/** A row of FREIGHT_ITEM and one of FREIGHT_ITEM_ARCHIVE, a table of the same columns. */
	@PlsqlPackage("FREIGHT_ARCHIVE")
	interface Archive {
		String describe(FreightItem pRow);

		String describeArchived(FreightItem pRow);
	}

	/** QUOTE_T, a RECORD of a package, and UFS_T, an INDEX BY. */
	@PlsqlPackage("FREIGHT_RECORDS")
	interface Records {
		Quote quoteOf(String pUf);

		List<String> ufs();
	}

	/** QUOTE_T is (UF, VALUE). */
	record Quote(BigDecimal value, String uf) {
	}

	@PlsqlPackage("FREIGHTS")
	interface Items {
		FreightItem itemOf(BigDecimal pId);
	}

	/** A row of FREIGHT_ITEM, and FREIGHT_ITEM_T. */
	record FreightItem(Long id, String uf) {
	}

	/** A row of PENITENT_IT_MOCKS_REGISTRY.REGION. */
	record Region(Long id, String uf, String name) {
	}

	private static DataSource pool;
	private static DataSource dataSource;

	private final ListAppender<ILoggingEvent> events = new ListAppender<>();
	private Level configured;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
	}

	private static Logger logger() {
		return (Logger) LoggerFactory.getLogger(MOCK);
	}

	@BeforeEach
	void capture() {
		configured = logger().getLevel();
		events.start();
		logger().addAppender(events);
	}

	@AfterEach
	void release() {
		logger().detachAppender(events);
		logger().setLevel(configured);
	}

	private List<String> lines() {
		return events.list.stream().map(e -> e.getLevel() + " " + e.getFormattedMessage()).toList();
	}

	@Test
	@DisplayName("at DEBUG: the edition, each stub and each verify, with their times")
	void debug() {
		logger().setLevel(Level.DEBUG);
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Freights mock = mocks.mock(Freights.class);
			when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));
			freights.calculate("SP", "CE");
			verify(mock).calculate("SP", "CE");
		}

		assertThat(lines()).hasSize(4);
		assertThat(lines().get(0)).matches("DEBUG Began mocks         : edition PENITENT_MOCK_\\w+ created in \\d+ ms");
		assertThat(lines().get(1)).matches(
				"DEBUG Stubbed routine     : PENITENT_IT_MOCKS\\.FREIGHTS\\.CALCULATE\\('SP', 'CE'\\) -> RETURN 24\\.90 in \\d+ ms");
		assertThat(lines().get(2)).isEqualTo(
				"DEBUG Verified routine    : PENITENT_IT_MOCKS.FREIGHTS.CALCULATE('SP', 'CE') called 1 time, as expected");
		assertThat(lines().get(3)).matches("DEBUG Ended mocks         : edition PENITENT_MOCK_\\w+ dropped in \\d+ ms");
	}

	@Test
	@DisplayName("at TRACE: the PL/SQL generated for each stub, too")
	void trace() {
		logger().setLevel(Level.TRACE);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenThrow(-20200, "no freight");
		}

		assertThat(lines()).anySatisfy(line -> assertThat(line)
				.startsWith("TRACE -> generated PL/SQL : FUNCTION calculate(")
				.contains("RAISE_APPLICATION_ERROR(-20200, 'no freight');")
				.contains("END calculate;"));
		assertThat(lines()).anySatisfy(line -> assertThat(line).matches(
				"DEBUG Stubbed routine     : PENITENT_IT_MOCKS\\.FREIGHTS\\.CALCULATE\\('SP', 'CE'\\)"
						+ " -> RAISE_APPLICATION_ERROR\\(-20200, 'no freight'\\) in \\d+ ms"));
	}

	@Test
	@DisplayName("at DEBUG: the subtype a %ROWTYPE record goes by in the edition, once per test, and its DDL at TRACE;"
			+ " the call log shows the name each call binds")
	void row_type() throws SQLException {
		// Oracle 11.2's calls send a %ROWTYPE field by field, through no type of the mocks (#452, #706)
		org.junit.jupiter.api.Assumptions.assumeTrue(databaseMajorVersion() >= 12,
				"Oracle 11.2 names no %ROWTYPE for the driver");
		logger().setLevel(Level.TRACE);
		Logger calls = (Logger) LoggerFactory.getLogger("io.github.rponte.penitent.call");
		Level callsConfigured = calls.getLevel();
		calls.setLevel(Level.DEBUG);
		calls.addAppender(events);
		try {
			Freights freights = PlsqlPackages.create(Freights.class, dataSource);
			try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
				mocks.begin();
				freights.describe(new FreightItem(1L, "SP"));
				freights.describe(new FreightItem(2L, "CE"));
				freights.calculate("SP", "CE");
			}
		} finally {
			calls.detachAppender(events);
			calls.setLevel(callsConfigured);
		}

		String alias = "PENITENT_IT_MOCKS\\.PENITENT_ROW_\\w+\\.ROW_T";
		assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).singleElement().asString()
				.matches("DEBUG Aliased row type    : \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM%ROWTYPE as " + alias + " in \\d+ ms");
		assertThat(lines()).anySatisfy(line -> assertThat(line).matches("(?s)TRACE -> generated PL/SQL : CREATE OR"
				+ " REPLACE PACKAGE \"PENITENT_IT_MOCKS\"\\.PENITENT_ROW_\\w+ AS\n +SUBTYPE ROW_T IS \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM%ROWTYPE;"
				+ "\n +TYPE LITERAL_T IS RECORD \\(\"ID\" \"PENITENT_IT_MOCKS\"\\.\"FREIGHT_ITEM\"\\.\"ID\"%TYPE, \"UF\""
				+ " \"PENITENT_IT_MOCKS\"\\.\"FREIGHT_ITEM\"\\.\"UF\"%TYPE\\);\n +END PENITENT_ROW_\\w+;"));
		assertThat(lines()).filteredOn(line -> line.contains("-> type name")).hasSize(2).allSatisfy(line -> assertThat(line)
				.matches("DEBUG -> type name        : \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM%ROWTYPE as " + alias));
		// which integration renamed it is no news to the reader: the line of each renaming, above, says what happened
		assertThat(lines()).noneMatch(line -> line.contains("Type names"));
	}

	@Test
	@DisplayName("from 18c on, a stub writes a RECORD and an INDEX BY as their qualified expressions, as before; below"
			+ " 18c, which has none, by the builders of a package compiled once in the test's edition, named as the types")
	void records_by_version() throws SQLException {
		logger().setLevel(Level.TRACE);
		Records records = PlsqlPackages.create(Records.class, dataSource);
		int major;
		try (Connection connection = pool.getConnection()) {
			major = connection.getMetaData().getDatabaseMajorVersion();
		}
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Records mock = mocks.mock(Records.class);
			when(mock.quoteOf("CE")).thenReturn(new Quote(BigDecimal.ONE, "CE"));
			when(mock.ufs()).thenReturn(List.of("SP", "CE"));
			assertThat(records.quoteOf("CE")).isEqualTo(new Quote(BigDecimal.ONE, "CE"));
			assertThat(records.ufs()).containsExactly("SP", "CE");
		}

		String generated = String.join("\n",
				lines().stream().filter(line -> line.startsWith("TRACE -> generated PL/SQL")).toList());
		if (major >= 18) {
			assertThat(generated).contains("RETURN \"PENITENT_IT_MOCKS\".\"FREIGHT_RECORDS\".\"QUOTE_T\"('CE', 1);")
					.contains("RETURN \"PENITENT_IT_MOCKS\".\"FREIGHT_RECORDS\".\"UFS_T\"(1 => 'SP', 2 => 'CE');")
					.doesNotContain("PENITENT_BUILD_");
			assertThat(lines()).noneMatch(line -> line.contains("Built types"));
		} else {
			String builders = "\"PENITENT_IT_MOCKS\"\\.PENITENT_BUILD_\\w{12}_1\\.";
			assertThat(generated).containsPattern("RETURN " + builders + "\"QUOTE_T\"\\('CE', 1\\);")
					.containsPattern("RETURN " + builders + "\"UFS_T\"\\(" + builders + "PENITENT_LIST_\\d+\\('SP', 'CE'\\)\\);")
					.doesNotContain("\"FREIGHT_RECORDS\".\"QUOTE_T\"(").doesNotContain("\"UFS_T\"(1 =>");
			// one package for the types of FREIGHT_RECORDS, built once, though two stubs use it
			assertThat(lines()).filteredOn(line -> line.contains("Built types")).singleElement().asString()
					.matches("DEBUG Built types\\s+: \"PENITENT_IT_MOCKS\"\\.\"FREIGHT_RECORDS\" as PENITENT_IT_MOCKS\\."
							+ "PENITENT_BUILD_\\w{12}_1 in \\d+ ms");
		}
	}

	@Test
	@DisplayName("each table gets a package of its own, numbered in the order the test binds them, created once; none on"
			+ " Oracle 11.2, whose calls send a %ROWTYPE field by field, and whose blocks take none (#452, #706)")
	void row_type_per_table() throws SQLException {
		boolean legacy = databaseMajorVersion() < 12;
		logger().setLevel(Level.DEBUG);
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		Blocks blocks = PlsqlPackages.create(Blocks.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			assertThat(freights.describe(new FreightItem(1L, "SP"))).isEqualTo("1/SP");
			assertThat(freights.describeRegion(new Region(2L, "CE", "Ceara"))).isEqualTo("2/CE");
			if (!legacy) {
				assertThat(blocks.describe(new FreightItem(3L, "RJ"))).isEqualTo("3/RJ");
			}
			assertThat(freights.describeRegion(new Region(4L, "BA", "Bahia"))).isEqualTo("4/BA");
		}

		if (legacy) {
			assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).isEmpty();
			return;
		}
		assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).satisfiesExactly(
				line -> assertThat(line).matches("DEBUG Aliased row type    : \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM%ROWTYPE as"
						+ " PENITENT_IT_MOCKS\\.PENITENT_ROW_\\w{12}_1\\.ROW_T in \\d+ ms"),
				line -> assertThat(line).matches("DEBUG Aliased row type    : \"PENITENT_IT_MOCKS_REGISTRY\"\\.REGION%ROWTYPE as"
						+ " PENITENT_IT_MOCKS\\.PENITENT_ROW_\\w{12}_2\\.ROW_T in \\d+ ms"));
	}

	@Test
	@DisplayName("two tables of the same columns: a package each, and before 18c, whose dictionary does not name the"
			+ " table, the first by owner and name for both, which makes the same call (#351); none on Oracle 11.2")
	void row_type_of_tables_of_the_same_columns() throws SQLException {
		logger().setLevel(Level.DEBUG);
		Archive archive = PlsqlPackages.create(Archive.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			assertThat(archive.describe(new FreightItem(1L, "SP"))).isEqualTo("1/SP");
			assertThat(archive.describeArchived(new FreightItem(2L, "CE"))).isEqualTo("archived 2/CE");
		}

		String item = "DEBUG Aliased row type    : \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM%ROWTYPE as"
				+ " PENITENT_IT_MOCKS\\.PENITENT_ROW_\\w{12}_1\\.ROW_T in \\d+ ms";
		if (databaseMajorVersion() < 12) {
			// Oracle 11.2's calls send a %ROWTYPE field by field, through no type of the mocks (#452, #706)
			assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).isEmpty();
		} else if (databaseMajorVersion() < 18) {
			assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).satisfiesExactly(
					line -> assertThat(line).matches(item));
		} else {
			assertThat(lines()).filteredOn(line -> line.contains("Aliased row type")).satisfiesExactly(
					line -> assertThat(line).matches(item),
					line -> assertThat(line).matches("DEBUG Aliased row type    : \"PENITENT_IT_MOCKS\"\\.FREIGHT_ITEM_ARCHIVE"
							+ "%ROWTYPE as PENITENT_IT_MOCKS\\.PENITENT_ROW_\\w{12}_2\\.ROW_T in \\d+ ms"));
		}
	}

	private static int databaseMajorVersion() throws SQLException {
		try (Connection connection = pool.getConnection()) {
			return connection.getMetaData().getDatabaseMajorVersion();
		}
	}

	@Test
	@DisplayName("at DEBUG: a stub that returns an object type shows its constructor")
	void composite_stub() {
		logger().setLevel(Level.DEBUG);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			when(mocks.mock(Items.class).itemOf(BigDecimal.ONE)).thenReturn(new FreightItem(1L, "SP"));
		}

		assertThat(lines()).anySatisfy(line -> assertThat(line).matches("DEBUG Stubbed routine     :"
				+ " PENITENT_IT_MOCKS\\.FREIGHTS\\.ITEM_OF\\(1\\) -> RETURN \"PENITENT_IT_MOCKS\"\\.\"FREIGHT_ITEM_T\"\\(1, 'SP'\\) in \\d+ ms"));
	}

	@Test
	@DisplayName("at DEBUG: each statement a script applies, with its time; at TRACE, its SQL")
	void applied_script() {
		logger().setLevel(Level.TRACE);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			mocks.applyScript("/mocks/freight-items-and-checkout.sql");
		}

		assertThat(lines()).filteredOn(line -> line.startsWith("DEBUG Applied SQL")).satisfiesExactly(
				line -> assertThat(line).matches("DEBUG Applied SQL         : /mocks/freight-items-and-checkout\\.sql,"
						+ " statement 1, CREATE OR REPLACE VIEW FREIGHT_ITEMS_V in \\d+ ms"),
				line -> assertThat(line).matches("DEBUG Applied SQL         : /mocks/freight-items-and-checkout\\.sql,"
						+ " statement 2, CREATE OR REPLACE PACKAGE BODY CHECKOUT in \\d+ ms"));
		assertThat(lines()).anySatisfy(line -> assertThat(line)
				.startsWith("TRACE -> applied SQL      : CREATE OR REPLACE VIEW freight_items_v AS"));
	}

	@Test
	@DisplayName("at WARN: an edition left by a run that died, when the next begin drops it")
	void leftover() {
		logger().setLevel(Level.WARN);
		TestDatabase.execute(pool, "CREATE EDITION PENITENT_MOCK_DIED AS CHILD OF ORA$BASE");

		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
		}

		assertThat(lines()).containsExactly(
				"WARN Dropped edition     : PENITENT_MOCK_DIED, left by a run that died before ending its mocks");
	}

	@Test
	@DisplayName("at INFO, the default for most applications: nothing")
	void info() {
		logger().setLevel(Level.INFO);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(BigDecimal.ONE);
		}

		assertThat(lines()).isEmpty();
	}
}
