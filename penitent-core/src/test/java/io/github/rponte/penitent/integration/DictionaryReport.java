package io.github.rponte.penitent.integration;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;

/**
 * Describing routines against a dictionary of an ERP's size (#262), which the test database's, of a few hundred
 * routines, is not: {@link ErpDictionary} builds thousands of packages in another schema, which a user calls through
 * grants and synonyms, and sees hundreds of thousands of arguments of, where the optimizer may choose another plan. A
 * report, not a check, as {@link DescribeTimingReport}: building takes a while and time varies with the machine, so it
 * only runs when asked.
 *
 * <pre>
 * ./mvnw -pl penitent-core test -Dtest=DictionaryReport -Dpenitent.dictionary.report=true \
 *     [-Dpenitent.dictionary.packages=2000] [-Dpenitent.dictionary.functions=500] [-Dpenitent.dictionary.others=500] \
 *     [-Dpenitent.dictionary.threads=4] [-Dpenitent.dictionary.runs=100] [-Doracle.database.image=...] \
 *     [-Dpenitent.dictionary.baseline=/path/to/main.md]
 * </pre>
 *
 * <p>The sizes default to #253's, an ERP's: a smaller dictionary is quicker to build, but on 21c, with 500 packages,
 * the optimizer chose another plan for one of the queries, so it is not the same. {@code CONTRIBUTING.md} says when to
 * run it, and how long building takes on each database.
 *
 * <p>It measures the library, in a session that compares in binary and in one that compares linguistically (#253): a
 * method's first call, of a scalar, of a routine with overloads and of an OBJECT, and {@code validate} of an interface
 * of 30 methods of a package and of 30 stand-alone functions through synonyms, each on a new proxy, many times. And
 * the queries it sent, from the shared pool: each one's plan hash, time and buffer gets per execution. The tables go to
 * the output and to {@code target/dictionary-report.md}, ready for a pull request, and the plans to
 * {@code target/dictionary-plans.txt}.
 *
 * <p>With {@code penitent.dictionary.baseline}, the path of an earlier run's {@code dictionary-report.md}, such as
 * {@code main}'s, the report also compares this run with it, through {@link ReportComparison}: what changed, in bold.
 */
class DictionaryReport extends OracleIntegrationTest {

	private static final int RUNS = Integer.getInteger("penitent.dictionary.runs", 100);

	record Address(String street, BigDecimal num) {
	}

	record Order(BigDecimal id, String customer, LocalDate placed) {
	}

	/** {@code ERP_APP.ORDERS_API}, through the private synonym {@code ORDERS_API}. */
	@PlsqlPackage("ORDERS_API")
	interface Orders {
		Order findOrder(BigDecimal id);

		Order findOrder(String customer, LocalDate placed);

		Order findOrder(String customer, LocalDate from, LocalDate to);

		BigDecimal total(String customer, LocalDate from, LocalDate to);

		Address shipTo(BigDecimal id);

		void place(String customer, BigDecimal amount, String note, PlsqlOut<BigDecimal> id);

		void changeAddress(BigDecimal id, Address address);

		void cancel(BigDecimal id, String reason, LocalDateTime at);

		Boolean isOpen(BigDecimal id);

		void setPriority(BigDecimal id, Boolean urgent);

		String status(BigDecimal id);

		String status(String customer, LocalDate placed);

		String note(BigDecimal id);

		void addNote(BigDecimal id, String note);

		LocalDateTime placedAt(BigDecimal id);

		LocalDate dueOn(BigDecimal id, BigDecimal days);

		void addItem(BigDecimal id, String product, BigDecimal quantity, BigDecimal price);

		void removeItem(BigDecimal id, String product);

		BigDecimal itemCount(BigDecimal id);

		BigDecimal discount(BigDecimal id, BigDecimal percent, String reason);

		void applyTax(BigDecimal id, BigDecimal rate, String region, LocalDate at);

		Order invoice(BigDecimal id);

		void copyOrder(BigDecimal id, String customer, PlsqlOut<BigDecimal> newId);

		String customerOf(BigDecimal id);

		void mergeOrders(BigDecimal from, BigDecimal into, LocalDateTime at);

		BigDecimal weight(BigDecimal id);

		void ship(BigDecimal id, Address address, LocalDateTime at, String carrier);

		Boolean delivered(BigDecimal id);

		void archive(LocalDate before, PlsqlOut<BigDecimal> count);

		String summary(String customer, LocalDate from, LocalDate to, Boolean open);
	}

	/** {@code ERP_APP.FN_1} to {@code FN_30}, through private synonyms of the same names. */
	@PlsqlSchema
	interface Functions {
		// @formatter:off
		@PlsqlRoutine("FN_1") BigDecimal fn1(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_2") BigDecimal fn2(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_3") BigDecimal fn3(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_4") BigDecimal fn4(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_5") BigDecimal fn5(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_6") BigDecimal fn6(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_7") BigDecimal fn7(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_8") BigDecimal fn8(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_9") BigDecimal fn9(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_10") BigDecimal fn10(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_11") BigDecimal fn11(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_12") BigDecimal fn12(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_13") BigDecimal fn13(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_14") BigDecimal fn14(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_15") BigDecimal fn15(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_16") BigDecimal fn16(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_17") BigDecimal fn17(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_18") BigDecimal fn18(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_19") BigDecimal fn19(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_20") BigDecimal fn20(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_21") BigDecimal fn21(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_22") BigDecimal fn22(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_23") BigDecimal fn23(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_24") BigDecimal fn24(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_25") BigDecimal fn25(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_26") BigDecimal fn26(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_27") BigDecimal fn27(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_28") BigDecimal fn28(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_29") BigDecimal fn29(BigDecimal a, String b, LocalDate c);
		@PlsqlRoutine("FN_30") BigDecimal fn30(BigDecimal a, String b, LocalDate c);
		// @formatter:on
	}

	/** A session of the application's user, as it compares text. */
	private record Session(String name, String init) {
	}

	private static final List<Session> SESSIONS = List.of(
			new Session("binary", "ALTER SESSION SET NLS_COMP = BINARY NLS_SORT = BINARY"),
			new Session("linguistic", "ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN"));

	private record Row(Session session, String scenario, DictionaryProfiler.Cost cost, double[] millis,
			Map<SharedPool.Cursor, SharedPool.Stats> cursors) {
	}

	@Test
	void report() throws Exception {
		assumeTrue(Boolean.getBoolean("penitent.dictionary.report"), "only when asked: -Dpenitent.dictionary.report=true");
		String baselinePath = System.getProperty("penitent.dictionary.baseline", "");
		// read before building, which takes minutes, and before this run writes over it
		String baseline = baselinePath.isEmpty() ? null : Files.readString(Path.of(baselinePath), StandardCharsets.UTF_8);
		ErpDictionary.Size size = new ErpDictionary.Size(Integer.getInteger("penitent.dictionary.packages", 2000),
				Integer.getInteger("penitent.dictionary.functions", 500),
				Integer.getInteger("penitent.dictionary.others", 500));
		ErpDictionary.Build build = ErpDictionary.build(size, Integer.getInteger("penitent.dictionary.threads", 4));
		System.out.println(size + ", " + build);
		// the tests log every call and its binds, which would be measured too
		Map<Logger, Level> levels = new java.util.LinkedHashMap<>();
		for (String name : List.of("io.github.rponte.penitent.call", "io.github.rponte.penitent.bind")) {
			Logger log = (Logger) LoggerFactory.getLogger(name);
			levels.put(log, log.getLevel());
			log.setLevel(Level.WARN);
		}
		try {
			measure(size, build, baseline);
		} finally {
			levels.forEach(Logger::setLevel);
		}
	}

	private void measure(ErpDictionary.Size size, ErpDictionary.Build build, String baseline) throws Exception {

		List<Row> rows = new ArrayList<>();
		StringBuilder plans = new StringBuilder();
		String version;
		try (Connection admin = adminConnection()) {
			version = admin.getMetaData().getDatabaseProductVersion().lines().reduce((a, b) -> b).orElse("")
					.replace("Version", "").trim();
			SharedPool pool = new SharedPool(admin, ErpDictionary.USER);
			for (Session session : SESSIONS) {
				try (HikariDataSource users = newPool(ErpDictionary.USER)) {
					users.setConnectionInitSql(session.init());
					try (DictionaryProfiler profiler = new DictionaryProfiler(users, adminConnection())) {
						rows.add(scenario(pool, profiler, session, "first call, scalar", Orders.class,
								o -> o.total("ACME", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))));
						rows.add(scenario(pool, profiler, session, "first call, 3 overloads", Orders.class,
								o -> o.findOrder(BigDecimal.ONE)));
						rows.add(scenario(pool, profiler, session, "first call, OBJECT", Orders.class,
								o -> o.shipTo(BigDecimal.ONE)));
						rows.add(scenario(pool, profiler, session, "validate, 30 methods of a package", Orders.class,
								DictionaryReport::validate));
						rows.add(scenario(pool, profiler, session, "validate, 30 stand-alone through synonyms",
								Functions.class, DictionaryReport::validate));
					}
				}
			}
			for (Row row : rows) {
				for (SharedPool.Cursor cursor : row.cursors().keySet()) {
					plans.append("## ").append(row.session().name()).append(", ").append(row.scenario()).append(": ")
							.append(cursor.sqlId()).append(" child ").append(cursor.child()).append("\n\n");
					pool.plan(cursor).forEach(line -> plans.append(line).append('\n'));
					plans.append('\n');
				}
			}
		}

		String table = table(version, size, build, rows);
		if (baseline != null) {
			table += "\n" + ReportComparison.compare(baseline, table);
		}
		System.out.println(table);
		write("dictionary-report.md", table);
		write("dictionary-plans.txt", plans.toString());
	}

	private static <T> Row scenario(SharedPool pool, DictionaryProfiler profiler, Session session, String name,
			Class<T> type, Function<T, Object> action) throws SQLException {
		double[] millis = new double[RUNS];
		DictionaryProfiler.Cost last = null;
		Map<SharedPool.Cursor, SharedPool.Stats> before = pool.snapshot();
		for (int run = -1; run < RUNS; run++) {
			T proxy = PlsqlPackages.create(type, profiler.dataSource());
			DictionaryProfiler.Cost cost = profiler.measure(() -> action.apply(proxy));
			if (run >= 0) { // run -1 warms the JVM and the database's caches, and fails the report if the call fails
				millis[run] = cost.nanos() / 1e6;
				last = cost;
			}
		}
		Arrays.sort(millis);
		return new Row(session, name, last, millis, SharedPool.since(before, pool.snapshot()));
	}

	private static Object validate(Object proxy) {
		PlsqlPackages.validate(proxy);
		return null;
	}

	private static String table(String version, ErpDictionary.Size size, ErpDictionary.Build build, List<Row> rows) {
		StringBuilder table = new StringBuilder(String.format(Locale.ROOT,
				"Oracle %s (%s), driver %s, %d runs each%n%nDictionary: %s; %s%n%n", version, DATABASE_IMAGE,
				new oracle.jdbc.OracleDriver().getMajorVersion(), RUNS, size, build));
		table.append("| Session | Scenario | Queries | Round trips | p50 | p90 | p99 |\n|---|---|---|---|---|---|---|\n");
		for (Row row : rows) {
			long trips = row.cost().roundTrips();
			table.append(String.format(Locale.ROOT, "| %s | %s | %d | %s | %.1f ms | %.1f ms | %.1f ms |%n",
					row.session().name(), row.scenario(), row.cost().count(), trips < 0 ? "n/a" : String.valueOf(trips),
					percentile(row.millis(), 50), percentile(row.millis(), 90), percentile(row.millis(), 99)));
		}
		table.append("\nFrom the shared pool, per execution:\n\n"
				+ "| Session | Scenario | Query | SQL_ID | Plan hash | Executions | Rows | Time | Buffer gets |\n"
				+ "|---|---|---|---|---|---|---|---|---|\n");
		for (Row row : rows) {
			row.cursors().forEach((cursor, stats) -> table.append(String.format(Locale.ROOT,
					"| %s | %s | %s | %s | %d | %d | %.0f | %.0f µs | %.0f |%n", row.session().name(), row.scenario(),
					query(stats.sql()), cursor.sqlId() + (cursor.child() > 0 ? " #" + cursor.child() : ""),
					stats.planHash(), stats.executions(), (double) stats.rows() / stats.executions(),
					(double) stats.micros() / stats.executions(), (double) stats.bufferGets() / stats.executions())));
		}
		return table.toString();
	}

	/** What a query reads: the signature query by its arguments, any other by its first view. */
	private static String query(String sql) {
		return sql.toLowerCase(Locale.ROOT).contains("all_arguments") ? "all_arguments" : DictionaryProfiler.viewOf(sql);
	}

	private static double percentile(double[] sorted, double p) {
		int index = (int) Math.ceil(p / 100 * sorted.length) - 1;
		return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
	}

	private static void write(String file, String content) throws IOException {
		Path target = Path.of("target", file);
		Files.createDirectories(target.getParent());
		Files.writeString(target, content, StandardCharsets.UTF_8);
	}
}
