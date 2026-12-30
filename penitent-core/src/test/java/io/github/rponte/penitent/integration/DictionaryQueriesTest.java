package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.RoutineSignatures;

/**
 * What describing routines costs, in dictionary queries and round trips to the database (#169): the first call of a
 * method, which describes it, and the validation of a whole interface, which describes every method. The next calls
 * cost none.
 *
 * <p>The numbers are today's, not a goal, and any change fails, in either direction: a change meant to lower them
 * updates them here, so its pull request shows the numbers before and after, and a change that raises them by
 * accident is noticed. The round trips are the measured session's own, read on an administrator's connection; where
 * they cannot be read, as on the 19c image, only the queries are checked. Time is not checked here, since it varies:
 * {@link DescribeTimingReport} reports it.
 *
 * <p>Before 18c, a routine that takes a composite costs up to three queries more, as 12.2's dictionary does not name the
 * table or cursor of a {@code %ROWTYPE}: the package's arguments at every level, which name a cursor's columns (#350);
 * the tables the package depends on, with their columns, for a table's {@code %ROWTYPE} (#340, #351); and the
 * package's cursors, by their shape (#350), only when an argument fits no table (#393). A package that depends on synonyms takes two more there, the
 * {@code NAME_RESOLVE} of those synonyms and the columns of the tables behind them (#414). {@link #before18c} gives
 * those numbers.
 */
class DictionaryQueriesTest extends OracleIntegrationTest {

	private final QueryCounter counter = new QueryCounter(DATA_SOURCE);

	private static HikariDataSource pool;
	private static DictionaryProfiler profiler;

	@BeforeAll
	static void measuredConnection() throws SQLException {
		pool = newPool();
		profiler = new DictionaryProfiler(pool, adminConnection());
	}

	@AfterAll
	static void close() throws SQLException {
		profiler.close();
		pool.close();
	}

	/**
	 * The cost of {@code action} on a new proxy, as the queries and round trips it took. It runs once before, on
	 * another proxy: the driver keeps the descriptors of the types it used in a cache of its connection, which the
	 * first use fills with round trips of its own, so only a connection that has seen the types gives the same
	 * number every time, as a pooled connection in an application does. The package RECORDs a method sends cost a
	 * round trip more, all of them, the block that asks which of their fields are {@code NOT NULL}, once per type
	 * (#436, #479).
	 */
	private static <T> void assertCost(Class<T> type, Function<T, Object> action, int queries, int roundTrips) {
		run(PlsqlPackages.create(type, profiler.dataSource()), action);
		T proxy = PlsqlPackages.create(type, profiler.dataSource());
		DictionaryProfiler.Cost cost = profiler.measure(() -> run(proxy, action));
		if (cost.roundTrips() < 0) {
			assertThat(cost.count()).as("dictionary queries: %s", cost).isEqualTo(queries);
		} else {
			assertThat(cost.count() + " queries, " + cost.roundTrips() + " round trips").as("%s", cost)
					.isEqualTo(queries + " queries, " + roundTrips + " round trips");
		}
	}

	/**
	 * {@code before18c} on a database before 18c, as 12.2, and {@code otherwise} from 18c on. Before 19c, a routine whose
	 * package takes a {@code %ROWTYPE} the dictionary does not name reads the tables its spec depends on from the
	 * cursor of a block that puts the session's NLS back (#430): one round trip more than a query, which brings its
	 * first rows with it, the block's and the cursor's first fetch.
	 */
	private static int before18c(int before18c, int otherwise) {
		return DATABASE_MAJOR_VERSION < 18 ? before18c : otherwise;
	}

	/**
	 * {@code on11} on Oracle 11.2, else {@link #before18c}'s (#685). Two things cost 11.2 other queries, both as Oracle
	 * documents: a routine without arguments has a row in {@code ALL_ARGUMENTS} before 12.1.0.2, so its versions need no
	 * other query; and a package's types are read from {@code ALL_ARGUMENTS}, as 11.2 has no {@code ALL_PLSQL_TYPES},
	 * new in 12.1 (#451).
	 */
	private static int byVersion(int on11, int before18c, int otherwise) {
		return DATABASE_MAJOR_VERSION < 12 ? on11 : before18c(before18c, otherwise);
	}

	private static <T> Object run(T proxy, Function<T, Object> action) {
		try {
			return action.apply(proxy);
		} catch (RuntimeException e) {
			// a test interface may hold a method that does not fit on purpose: its cost counts all the same
			return e;
		}
	}

	private static Object validate(Object proxy) {
		PlsqlPackages.validate(proxy);
		return null;
	}

	@Test
	@DisplayName("the first call of a scalar routine")
	void scalar() {
		assertCost(ScalarsTest.Scalars.class, s -> s.plus(BigDecimal.ONE, BigDecimal.ONE), 2, 3);
	}

	@Test
	@DisplayName("the first call of a routine that takes an OBJECT: one more query, for its attributes")
	void object() {
		assertCost(ObjectTypesTest.Composites.class, s -> s.echoAddress(new ObjectTypesTest.Address("A", 1)), 3, 4);
	}

	@Test
	@DisplayName("the first call of a routine that takes a collection of OBJECT")
	void collection_of_objects() {
		assertCost(CollectionsTest.Composites.class,
				s -> s.echoAddresses(List.of(new CollectionsTest.Address("A", 1))), 5, 6);
	}

	@Test
	@DisplayName("the first call of a routine that takes an OBJECT with nested OBJECTs and collections")
	void nested_object() {
		assertCost(ObjectTypesTest.Composites.class, s -> s.echoCustomer(customer()), 6, 7);
	}

	@Test
	@DisplayName("the first call of a routine that takes a package RECORD")
	void record() {
		assertCost(RecordAndRowtypeTest.Composites.class,
				s -> s.echoRecord(new RecordAndRowtypeTest.MiniItem(1L, "one", BigDecimal.ONE)), byVersion(6, 5, 3),
				byVersion(9, 8, 5));
	}

	@Test
	@DisplayName("the first call of a routine that takes a %ROWTYPE")
	void rowtype() {
		assertCost(RecordAndRowtypeTest.Composites.class, s -> s.echoRowtype(new RecordAndRowtypeTest.Item(1L, "one",
				BigDecimal.ONE, LocalDate.parse("2018-01-15"))), before18c(5, 3), before18c(7, 4));
	}

	/**
	 * Before 18c, an unnamed {@code %ROWTYPE} is bound as a table's of its shape, else as a cursor's of the package
	 * (#350, #351). The cursors cost about 32,000 buffer gets on 12.2, even when there are none (#393), so they are
	 * read only for an argument that no table fits.
	 */
	@Test
	@DisplayName("the first call of a routine that takes a table's %ROWTYPE reads no cursors")
	void rowtype_reads_no_cursors() {
		RecordAndRowtypeTest.Item item = new RecordAndRowtypeTest.Item(1L, "one", BigDecimal.ONE,
				LocalDate.parse("2018-01-15"));
		run(PlsqlPackages.create(RecordAndRowtypeTest.Composites.class, profiler.dataSource()), s -> s.echoRowtype(item));
		RecordAndRowtypeTest.Composites proxy = PlsqlPackages.create(RecordAndRowtypeTest.Composites.class,
				profiler.dataSource());

		DictionaryProfiler.Cost cost = profiler.measure(() -> proxy.echoRowtype(item));

		assertThat(cost.queries()).extracting(DictionaryProfiler.Query::sql)
				.noneMatch(sql -> sql.toUpperCase(Locale.ROOT).contains("'CURSOR ROWTYPE'"));
	}

	/**
	 * {@code ALL_SYNONYMS} costs about 42,000 buffer gets a query on 12.2 in a session that compares in binary, and
	 * about 660,000 in one that compares linguistically, 41 s on an emulated database, whatever the query's shape;
	 * under a millisecond on 19c and 26ai (#393). Before 18c, the tables a package depends on are read for its {@code %ROWTYPE} arguments, and
	 * the synonyms among them resolved by {@code NAME_RESOLVE} (#414).
	 */
	@Test
	@DisplayName("the first call of a routine that takes a table's %ROWTYPE through a synonym reads no ALL_SYNONYMS")
	void rowtype_through_a_synonym() {
		TypesThroughSynonymsTest.Item item = new TypesThroughSynonymsTest.Item(3, "three");
		run(PlsqlPackages.create(TypesThroughSynonymsTest.Synonyms.class, profiler.dataSource()), s -> s.item(item));
		TypesThroughSynonymsTest.Synonyms proxy = PlsqlPackages.create(TypesThroughSynonymsTest.Synonyms.class,
				profiler.dataSource());

		DictionaryProfiler.Cost cost = profiler.measure(() -> proxy.item(item));

		assertThat(cost.queries()).extracting(DictionaryProfiler.Query::sql)
				.noneMatch(sql -> sql.toLowerCase(Locale.ROOT).contains("all_synonyms"));
	}

	@Test
	@DisplayName("the first call of a routine that takes a RECORD named through a public synonym: NAME_RESOLVE too,"
			+ " a round trip for each kind of the package's synonyms, of packages, of types and of a table, a synonym of a"
			+ " synonym included")
	void record_through_a_synonym() {
		TypesThroughSynonymsTest.Entry entry = new TypesThroughSynonymsTest.Entry(1, "one");
		assertCost(TypesThroughSynonymsTest.Synonyms.class,
				s -> s.publicEntry(entry, new PlsqlOut<>(), PlsqlOut.of(entry)), byVersion(16, 9, 6),
				byVersion(19, 12, 8));
	}

	@Test
	@DisplayName("the first call of a routine that takes an OBJECT whose attributes are named through synonyms")
	void attributes_through_synonyms() {
		TypesThroughSynonymsTest.Address address = new TypesThroughSynonymsTest.Address("A", 1);
		assertCost(TypesThroughSynonymsTest.Synonyms.class,
				s -> s.holder(new TypesThroughSynonymsTest.Holder(address, address, List.of("a"))), before18c(15, 12),
				before18c(17, 13));
	}

	@Test
	@DisplayName("the first call of a routine that takes a collection of RECORD")
	void collection_of_records() {
		assertCost(RecordAndRowtypeTest.Composites.class,
				s -> s.echoRecords(List.of(new RecordAndRowtypeTest.MiniItem(1L, "one", BigDecimal.ONE))),
				byVersion(10, 7, 5), byVersion(13, 10, 7));
	}

	@Test
	@DisplayName("the first call of a routine that takes a collection of collections")
	void collection_of_collections() {
		assertCost(CollectionsTest.Shapes.class, s -> s.echoMatrix(List.of(List.of("a"))), 5, 6);
	}

	@Test
	@DisplayName("the first call of a routine that takes a RECORD with a RECORD, an OBJECT and collections")
	void rich_record() {
		assertCost(RecordAndRowtypeTest.Composites.class, s -> s.echoRichRecord(new RecordAndRowtypeTest.RichRecord(1L,
				new RecordAndRowtypeTest.MiniItem(1L, "one", BigDecimal.ONE), new RecordAndRowtypeTest.Address("A", 1),
				List.of("a"), List.of("b"))), byVersion(16, 11, 9), byVersion(19, 14, 11));
	}

	@Test
	@DisplayName("the first call of a block whose @PlsqlType names a type through a synonym")
	void block_type_through_synonym() {
		assertCost(BlockTypesElsewhereTest.Blocks.class,
				s -> s.streetOfSynonym(new BlockTypesElsewhereTest.Address("A", 1)), 4, 5);
	}

	@Test
	@DisplayName("the first call of a block whose @PlsqlType names a type through a synonym of a synonym")
	void block_type_through_chained_synonym() {
		assertCost(BlockTypesElsewhereTest.Blocks.class,
				s -> s.streetOfChainedSynonym(new BlockTypesElsewhereTest.Address("A", 1)), 4, 5);
	}

	@Test
	@DisplayName("validating an interface of 24 scalar methods")
	void validate_scalars() {
		assertCost(ScalarsTest.Scalars.class, DictionaryQueriesTest::validate, byVersion(2, 4, 4), byVersion(2, 4, 4));
	}

	@Test
	@DisplayName("validating an interface of 33 methods with OUT parameters and composites")
	void validate_outputs() {
		assertCost(OutParametersTest.Outputs.class, DictionaryQueriesTest::validate, byVersion(13, 11, 9),
				byVersion(15, 13, 10));
	}

	@Test
	@DisplayName("validating an interface of 36 methods over overloaded routines: more rows, so more round trips")
	void validate_overloads() {
		assertCost(OverloadingTest.Overload.class, DictionaryQueriesTest::validate, 4, 4);
	}

	@Test
	@DisplayName("validating an interface of 38 methods")
	void validate_time_zones() {
		assertCost(TimeZoneTest.TimeZones.class, DictionaryQueriesTest::validate, 4, 4);
	}

	@Test
	@DisplayName("validating an @PlsqlSchema interface of 30 standalone routines, some through synonyms")
	void validate_standalone() {
		assertCost(StandaloneResolutionTest.Legacy.class, DictionaryQueriesTest::validate, 3, 3);
	}

	/**
	 * Oracle 12.2 reads its CDB views, as {@code ALL_ARGUMENTS}, through parallel servers, whose waits {@code V$SQL}
	 * does not count, and which made a first call slow (#354); 19.19 on premises reads {@code ALL_PROCEDURES} so too,
	 * the count of versions through 12 PX servers, measured with {@code dvtoever/oracle:19.3.0-ee-slim-faststart}
	 * (#674). Where the session's statistics cannot be read, as on the 19c image, there is nothing to check.
	 */
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "package", "standalone" })
	@DisplayName("validating an interface reads the dictionary without parallel servers")
	void serially(String kind) {
		Class<?> type = kind.equals("package") ? OverloadingTest.Overload.class : StandaloneResolutionTest.Legacy.class;
		Object proxy = PlsqlPackages.create(type, profiler.dataSource());
		long before = profiler.statistic("queries parallelized");
		assumeTrue(before >= 0, "the session's statistics cannot be read here");

		run(proxy, DictionaryQueriesTest::validate);

		assertThat(profiler.statistic("queries parallelized") - before).as("queries parallelized").isZero();
	}

	/**
	 * By owner and name, a routine's arguments cost the owner's whole schema on 12.2: {@code ALL_ARGUMENTS} exposes
	 * the package's name through an expression, so Oracle reads every object of the owner, and every argument of each,
	 * before it filters them, about 46,000 buffer gets and 100 ms with a dictionary of an ERP's size (#354). By the
	 * object id that {@code NAME_RESOLVE} returns, Oracle reads the object alone, in a session that compares in binary
	 * and in one that compares linguistically, where {@code ALL_PROCEDURES} by owner and name read about as much as
	 * by name alone, until the count of versions read it by the number too (#378).
	 *
	 * <p>The rows must be the same on every version. The buffer gets are compared where reading by name costs them:
	 * on 23ai and 26ai, a query repeated on the same session read almost none either way, 0 to 3 in 20 executions,
	 * and where {@code V$SQL} cannot be read, as on the 19c image, there is nothing to compare.
	 */
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "package, binary", "package, linguistic", "standalone, binary", "standalone, linguistic" })
	@DisplayName("a routine's signature, read by its object id: the same, in fewer buffer gets than by owner and name")
	void signature_by_object_id(String kind) throws SQLException {
		String owner = OracleUnderTest.USER.toUpperCase(Locale.ROOT);
		boolean inPackage = kind.startsWith("package");
		boolean linguistic = kind.endsWith("linguistic");
		try {
			if (linguistic) {
				session("ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
			}
			signatureByObjectId(owner, inPackage);
		} finally {
			session("ALTER SESSION SET NLS_COMP = BINARY NLS_SORT = BINARY");
		}
	}

	private static void session(String statement) throws SQLException {
		try (java.sql.Statement alter = profiler.dataSource().getConnection().createStatement()) {
			alter.execute(statement);
		}
	}

	private static void signatureByObjectId(String owner, boolean inPackage) throws SQLException {
		String object = inPackage ? "FIXTURE_SCALARS" : "LEG_OWN_01";
		String routine = inPackage ? "PLUS" : object;
		Dictionary dictionary = new Dictionary(profiler.dataSource().getConnection());
		long id = dictionary.resolve(List.of('"' + object + '"')).each().get(0).objectNumber();
		RoutineSignatures[] read = new RoutineSignatures[2];
		Runnable byName = () -> read[0] = dictionary.signatures(owner, inPackage ? object : null, List.of(routine));
		Runnable byId = () -> read[1] = dictionary.signatures(owner, inPackage ? object : null, List.of(routine),
				Map.of(routine, id));
		// parsed first: a hard parse reads the dictionary as well
		byName.run();
		byId.run();

		long byNameGets = profiler.argumentGets(() -> repeat(byName, EXECUTIONS));
		long byIdGets = profiler.argumentGets(() -> repeat(byId, EXECUTIONS));

		assertThat(id).as("object id").isPositive();
		assertThat(read[1].of(routine)).isPresent().isEqualTo(read[0].of(routine));
		if (byNameGets >= EXECUTIONS * 100L) {
			assertThat(byIdGets).as("buffer gets of %d executions by object id, against %d by owner and name",
					EXECUTIONS, byNameGets).isLessThan(byNameGets / 2);
		}
	}

	/**
	 * The views of a package's types, {@code ALL_PLSQL_TYPES}, {@code ALL_PLSQL_TYPE_ATTRS} and
	 * {@code ALL_PLSQL_COLL_TYPES}, reach a package's types by {@code TYPE$.PACKAGE_OBJ#} and
	 * {@code COLLECTION$.PACKAGE_OBJ#}, which no index leads with. On 12.2, Oracle reads the whole of the
	 * {@code TYPE$} cluster for them, and of {@code COLLECTION$}: about 3,000 to 7,000 buffer gets a query with the
	 * image's dictionary, which grow with every type of the database, 11,600 to 20,200 with an ERP's (#360). Through the
	 * indexes that hold the package's object number, a fast full scan reads about 40 to 400.
	 *
	 * <p>The views have no column of the package's object id, so the filter cannot change, as it did for
	 * {@code ALL_ARGUMENTS} (#354). A RECORD with collections reads all three views; a cursor's {@code %ROWTYPE}, the
	 * cursors of the package, before 18c. In a session that compares linguistically, the filters by owner and package
	 * reach no index, and the branch of a table's {@code %ROWTYPE} as an attribute read the whole of {@code OBJ$} and
	 * looked up {@code ATTRIBUTE$} for each object, about 2,100 buffer gets, until it was led from the package's types.
	 * A cursor of another package is read with the cursors of the packages the spec depends on, in one query of a list
	 * of packages, which the same hints reach, about 600 buffer gets a package with an ERP's dictionary (#382).
	 */
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "record, binary", "record, linguistic", "cursor, binary", "cursor, linguistic",
			"another package's cursor, binary", "another package's cursor, linguistic" })
	@DisplayName("a package's types are read in few buffer gets, as the indexes of their package reach them")
	void package_types_in_few_buffer_gets(String kind) throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 has none of these views, new in 12.1: it reads a package's"
				+ " types from ALL_ARGUMENTS (#451)");
		Runnable firstCall = kind.startsWith("record")
				? () -> PlsqlPackages.create(RecordAndRowtypeTest.Composites.class, profiler.dataSource())
						.echoRichRecord(new RecordAndRowtypeTest.RichRecord(1L,
								new RecordAndRowtypeTest.MiniItem(1L, "one", BigDecimal.ONE),
								new RecordAndRowtypeTest.Address("A", 1), List.of("a"), List.of("b")))
				: kind.startsWith("cursor")
						? () -> PlsqlPackages.create(RowtypeArgumentsTest.CursorRow.class, profiler.dataSource())
								.idOf(new RowtypeArgumentsTest.ItemId(1L, "one"))
						: () -> PlsqlPackages.create(RowtypeOfAnotherPackageTest.Others.class, profiler.dataSource())
								.labelOf(new RowtypeOfAnotherPackageTest.OwnerRow(1L, "one", BigDecimal.ONE));
		try {
			if (kind.endsWith("linguistic")) {
				session("ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
			}
			// parsed first: a hard parse reads the dictionary as well
			firstCall.run();

			DictionaryProfiler.Gets gets = profiler.gets("%all_plsql_%", () -> repeat(firstCall, 5));

			assumeTrue(gets.perExecution() >= 0, "V$SQL cannot be read here");
			assertThat(gets.perExecution()).as("buffer gets per query of a package's types, %s", gets)
					.isLessThan(1_000);
		} finally {
			session("ALTER SESSION SET NLS_COMP = BINARY NLS_SORT = BINARY");
		}
	}

	/**
	 * The packages a spec depends on, whose cursors another package's cursor's {@code %ROWTYPE} is found among before
	 * 18c (#382), listed by the package's object id, in {@code PUBLIC_DEPENDENCY}, which Oracle 12.2 reaches by an
	 * index: by owner and name, {@code ALL_DEPENDENCIES} read about 470 buffer gets with an ERP's dictionary, 490 in a
	 * session that compares linguistically, where by object id it read 55 in both, the same packages, but one the user
	 * cannot see, which has no cursor it can see either.
	 */
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "binary", "linguistic" })
	@DisplayName("the packages a spec depends on are listed by its object id, in few buffer gets")
	void depended_packages_by_object_id(String comparison) throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 lists no package's cursors, and reads none (#685)");
		Runnable firstCall = () -> PlsqlPackages.create(RowtypeOfAnotherPackageTest.Others.class, profiler.dataSource())
				.labelOf(new RowtypeOfAnotherPackageTest.OwnerRow(1L, "one", BigDecimal.ONE));
		try {
			if (comparison.equals("linguistic")) {
				session("ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
			}
			firstCall.run();

			DictionaryProfiler.Gets[] listed = new DictionaryProfiler.Gets[2];
			listed[0] = profiler.gets("%referenced_type in ('package')%", () -> listed[1] = profiler
					.gets("%from public_dependency%", () -> repeat(firstCall, 5)));
			assumeTrue(listed[0].bufferGets() >= 0 && listed[1].bufferGets() >= 0, "V$SQL cannot be read here");
			assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, the dictionary names the argument's cursor");

			long gets = listed[0].bufferGets() + listed[1].bufferGets();
			long executions = listed[0].executions() + listed[1].executions();
			assertThat(executions).as("queries listing the packages").isPositive();
			assertThat(gets / executions).as("buffer gets a query listing the packages, %s and %s", listed[0],
					listed[1]).isLessThan(200);
		} finally {
			session("ALTER SESSION SET NLS_COMP = BINARY NLS_SORT = BINARY");
		}
	}

	/**
	 * The tables a spec depends on, as which #351 binds a {@code %ROWTYPE} the dictionary does not name before 18c,
	 * read in binary in a session that compares linguistically, in a block that puts the session's {@code NLS_COMP}
	 * and {@code NLS_SORT} back, as #415 reads {@code ALL_SYNONYMS} (#430). Linguistically, that query took 25 ms on
	 * 12.2 with an ERP's dictionary, where in the block it took 13, the same rows; a cursor opened in binary compares
	 * in binary when its rows are read after, measured there. With the test's small dictionary the two read about the
	 * same buffer gets, so what tells them apart is the plan: a query that compares linguistically filters by
	 * {@code NLSSORT(...)}, which a plan of the tables' query must not have.
	 */
	@Test
	@DisplayName("the tables a spec depends on are read in binary, the session's NLS put back")
	void depended_tables_in_binary() throws SQLException {
		RowtypeArgumentsTest.Item item = new RowtypeArgumentsTest.Item(1L, "one", BigDecimal.ONE,
				java.time.LocalDate.of(2018, 1, 15));
		String[] described = new String[1];
		Runnable firstCall = () -> described[0] = PlsqlPackages
				.create(RowtypeArgumentsTest.Unnamed.class, profiler.dataSource()).descriptionOf(item);
		String tablesQuery = "%from all_dependencies d%left join all_tab_columns c%";
		try {
			firstCall.run();
			DictionaryProfiler.Gets binary = profiler.gets(tablesQuery, () -> repeat(firstCall, 5));

			session("ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
			String before = nls();
			firstCall.run();
			DictionaryProfiler.Gets linguistic = profiler.gets(tablesQuery, () -> repeat(firstCall, 5));

			assertThat(described[0]).isEqualTo("one");
			assertThat(nls()).as("the session's NLS after the calls").isEqualTo(before);
			assumeTrue(binary.perExecution() >= 0 && linguistic.perExecution() >= 0,
					"V$SQL cannot be read here, or the dictionary names the %ROWTYPE's table");
			assertThat(linguisticPlans(tablesQuery)).as("plans of the tables' query that compare linguistically,"
					+ " %s linguistically, %s in binary", linguistic, binary).isZero();
		} finally {
			session("ALTER SESSION SET NLS_COMP = BINARY NLS_SORT = BINARY");
		}
	}

	/** How many plans of the queries {@code like} the pattern filter by {@code NLSSORT}, as a linguistic one does. */
	private static int linguisticPlans(String like) throws SQLException {
		try (java.sql.Connection admin = adminConnection();
				java.sql.PreparedStatement select = admin.prepareStatement("""
						select count(*) from v$sql s
						  join v$sql_plan p on p.sql_id = s.sql_id and p.child_number = s.child_number
						 where lower(s.sql_fulltext) like ?
						   and (upper(p.access_predicates) like '%NLSSORT%' or upper(p.filter_predicates) like '%NLSSORT%')
						""")) {
			select.setString(1, like);
			try (java.sql.ResultSet rs = select.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		}
	}

	/** The measured session's NLS_COMP and NLS_SORT. */
	private static String nls() throws SQLException {
		try (java.sql.Statement statement = profiler.dataSource().getConnection().createStatement();
				java.sql.ResultSet rs = statement.executeQuery("select listagg(parameter || '=' || value, ' ')"
						+ " within group (order by parameter) from nls_session_parameters"
						+ " where parameter in ('NLS_COMP', 'NLS_SORT')")) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static final int EXECUTIONS = 20;

	private static void repeat(Runnable action, int times) {
		for (int i = 0; i < times; i++) {
			action.run();
		}
	}

	@Test
	@DisplayName("after validate, a call reads nothing from the dictionary")
	void validate_warms_the_cache() {
		ObjectTypesTest.Composites composites = PlsqlPackages.create(ObjectTypesTest.Composites.class,
				counter.dataSource());
		PlsqlPackages.validate(composites);
		counter.reset();

		composites.echoCustomer(customer());
		composites.echoAddress(new ObjectTypesTest.Address("A", 1));
		composites.customerName(customer());

		assertThat(counter.dictionaryQueries()).isZero();
	}

	@Test
	@DisplayName("the cache belongs to each instance: a second create of the same interface reads the dictionary again")
	void cache_per_instance() {
		ScalarsTest.Scalars first = PlsqlPackages.create(ScalarsTest.Scalars.class, counter.dataSource());
		first.plus(BigDecimal.ONE, BigDecimal.ONE);

		ScalarsTest.Scalars second = PlsqlPackages.create(ScalarsTest.Scalars.class, counter.dataSource());
		counter.reset();
		second.plus(BigDecimal.ONE, BigDecimal.ONE);

		assertThat(counter.dictionaryQueries()).isEqualTo(2);
	}

	@Test
	@DisplayName("the next call of a method reads nothing")
	void next_call() {
		ScalarsTest.Scalars scalars = PlsqlPackages.create(ScalarsTest.Scalars.class, counter.dataSource());
		scalars.plus(BigDecimal.ONE, BigDecimal.ONE);
		counter.reset();
		scalars.plus(BigDecimal.ONE, BigDecimal.ONE);

		assertThat(counter.dictionaryQueries()).isZero();
	}

	private static ObjectTypesTest.Customer customer() {
		return new ObjectTypesTest.Customer(List.of(new ObjectTypesTest.Address("B", 2)), 7L, "Ann Doe", true, true,
				LocalDate.parse("1990-05-20"), ObjectTypesTest.Status.NEW, new ObjectTypesTest.Address("A", 1),
				new String[] { "Annie" });
	}
}
