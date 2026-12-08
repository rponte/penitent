package io.github.rponte.penitent.integration;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackages;

/**
 * Validating an application's hundreds of interfaces at once, as validation at startup does (#377), against the
 * dictionary of an ERP's size of {@link DictionaryReport}: one interface per generated package {@code ERP_APP.PKG_n},
 * reached through a private synonym, its methods generated from the package's spec, so that each interface maps 20 to
 * 30 routines, overloads, an {@code OUT}, the schema-level OBJECT {@code ADDRESS_T} that every package shares and the
 * package's own RECORD {@code REC_T}. A report, not a check, as {@link DictionaryReport}: it only runs when asked.
 *
 * <pre>
 * ./mvnw -pl penitent-core test -Dtest=ValidationAtScaleReport -Dpenitent.scale.report=true \
 *     [-Dpenitent.scale.interfaces=100,300,500] [-Dpenitent.scale.threads=4,8] [-Dpenitent.scale.runs=3] \
 *     [-Dpenitent.dictionary.packages=2000] [-Dpenitent.dictionary.functions=500] [-Dpenitent.dictionary.others=500] \
 *     [-Doracle.database.image=...]
 * </pre>
 *
 * <p>For each number of interfaces, on new proxies each run, as a new application's:
 *
 * <ul>
 * <li><b>One after another,</b> as {@code PlsqlPackagesValidator} validates them, on one measured connection: the
 * total time, each interface's, the dictionary queries by the view they read, and the round trips.</li>
 * <li><b>On threads,</b> each interface validated by a task of its own on a pool of as many connections: the total
 * time only, to tell whether validating in parallel would pay.</li>
 * </ul>
 *
 * <p>Every run after one that warms the JVM and the shared pool: the times are a warm database's, the cost an
 * application's restart sees, not its very first start after the database's. The table goes to the output and to
 * {@code target/validation-at-scale-report.md}.
 */
class ValidationAtScaleReport extends OracleIntegrationTest {

	private static final int RUNS = Integer.getInteger("penitent.scale.runs", 3);

	private static final String GENERATED = "io.github.rponte.penitent.integration.generated";

	/** The signature of a routine, from a line of the spec. */
	private static final Pattern ROUTINE = Pattern
			.compile("(?m)^\\s*(FUNCTION|PROCEDURE) routine_(\\d+)\\(([^)]*)\\)( RETURN NUMBER)?;$");

	private static final Map<String, String> JAVA_TYPES = Map.of("NUMBER", "java.math.BigDecimal", "VARCHAR2", "String",
			"DATE", "java.time.LocalDate", "TIMESTAMP", "java.time.LocalDateTime", "CLOB", "String", "address_t",
			"Address", "rec_t", "Rec", "BOOLEAN", "Boolean");

	/** One way to validate N interfaces, and what it cost. */
	private record Row(int interfaces, String how, double[] totalMillis, double[] eachMillis,
			DictionaryProfiler.Cost cost, Map<SharedPool.Cursor, SharedPool.Stats> cursors) {
	}

	@Test
	void report() throws Exception {
		assumeTrue(Boolean.getBoolean("penitent.scale.report"), "only when asked: -Dpenitent.scale.report=true");
		int[] counts = ints(System.getProperty("penitent.scale.interfaces", "100,300,500"));
		int[] threads = ints(System.getProperty("penitent.scale.threads", "4,8"));
		int most = Arrays.stream(counts).max().orElseThrow();
		ErpDictionary.Size size = new ErpDictionary.Size(
				Math.max(most, Integer.getInteger("penitent.dictionary.packages", 2000)),
				Integer.getInteger("penitent.dictionary.functions", 500),
				Integer.getInteger("penitent.dictionary.others", 500));
		ErpDictionary.Build build = ErpDictionary.build(size, Integer.getInteger("penitent.dictionary.threads", 4));
		System.out.println(size + ", " + build);
		try (Connection user = connectionAs(ErpDictionary.USER); var statement = user.createStatement()) {
			statement.execute("BEGIN FOR i IN 1 .. " + most + " LOOP EXECUTE IMMEDIATE 'CREATE SYNONYM pkg_' || i"
					+ " || ' FOR " + ErpDictionary.APP + ".pkg_' || i; END LOOP; END;");
		}
		List<Class<?>> interfaces = compile(most);

		Map<Logger, Level> levels = new LinkedHashMap<>();
		for (String name : List.of("io.github.rponte.penitent.call", "io.github.rponte.penitent.bind")) {
			Logger log = (Logger) LoggerFactory.getLogger(name);
			levels.put(log, log.getLevel());
			log.setLevel(Level.WARN);
		}
		try {
			measure(size, build, interfaces, counts, threads);
		} finally {
			levels.forEach(Logger::setLevel);
		}
	}

	private void measure(ErpDictionary.Size size, ErpDictionary.Build build, List<Class<?>> interfaces, int[] counts,
			int[] threads) throws Exception {
		List<Row> rows = new ArrayList<>();
		String version;
		try (Connection admin = adminConnection()) {
			version = admin.getMetaData().getDatabaseProductVersion().lines().reduce((a, b) -> b).orElse("")
					.replace("Version", "").trim();
		}
		try (Connection admin = adminConnection(); HikariDataSource users = newPool(ErpDictionary.USER);
				DictionaryProfiler profiler = new DictionaryProfiler(users, adminConnection())) {
			SharedPool pool = new SharedPool(admin, ErpDictionary.USER);
			validateEach(profiler.dataSource(), interfaces); // warms the JVM and the shared pool
			for (int count : counts) {
				rows.add(oneAfterAnother(pool, profiler, interfaces.subList(0, count)));
			}
			StringBuilder plans = new StringBuilder();
			for (Map.Entry<SharedPool.Cursor, SharedPool.Stats> cursor : rows.get(rows.size() - 1).cursors().entrySet()) {
				plans.append("## ").append(cursor.getKey().sqlId()).append(" child ").append(cursor.getKey().child())
						.append("\n\n").append(cursor.getValue().sql()).append("\n\n");
				pool.plan(cursor.getKey()).forEach(line -> plans.append(line).append('\n'));
				plans.append('\n');
			}
			Files.createDirectories(Path.of("target"));
			Files.writeString(Path.of("target", "validation-at-scale-plans.txt"), plans, StandardCharsets.UTF_8);
		}
		for (int count : counts) {
			for (int threadCount : threads) {
				rows.add(onThreads(interfaces.subList(0, count), threadCount));
			}
		}
		String table = table(version, size, build, rows);
		System.out.println(table);
		Path target = Path.of("target", "validation-at-scale-report.md");
		Files.createDirectories(target.getParent());
		Files.writeString(target, table, StandardCharsets.UTF_8);
	}

	private static Row oneAfterAnother(SharedPool pool, DictionaryProfiler profiler, List<Class<?>> interfaces)
			throws java.sql.SQLException {
		Map<SharedPool.Cursor, SharedPool.Stats> before = pool.snapshot();
		double[] totals = new double[RUNS];
		double[] each = null;
		DictionaryProfiler.Cost last = null;
		for (int run = 0; run < RUNS; run++) {
			double[][] times = new double[1][];
			DictionaryProfiler.Cost cost = profiler.measure(() -> {
				times[0] = validateEach(profiler.dataSource(), interfaces);
				return null;
			});
			totals[run] = cost.nanos() / 1e6;
			each = times[0];
			last = cost;
		}
		Arrays.sort(totals);
		Arrays.sort(each);
		return new Row(interfaces.size(), "one after another", totals, each, last,
				SharedPool.since(before, pool.snapshot()));
	}

	/** Validates each interface on a new proxy, as {@code PlsqlPackagesValidator} does, and says how long each took. */
	private static double[] validateEach(DataSource dataSource, List<Class<?>> interfaces) {
		double[] each = new double[interfaces.size()];
		for (int i = 0; i < interfaces.size(); i++) {
			Object proxy = PlsqlPackages.create(interfaces.get(i), dataSource);
			long start = System.nanoTime();
			PlsqlPackages.validate(proxy);
			each[i] = (System.nanoTime() - start) / 1e6;
		}
		return each;
	}

	private static Row onThreads(List<Class<?>> interfaces, int threads) throws Exception {
		double[] totals = new double[RUNS];
		try (HikariDataSource users = newPool(ErpDictionary.USER)) {
			users.setMaximumPoolSize(threads);
			users.setMinimumIdle(threads);
			ExecutorService pool = Executors.newFixedThreadPool(threads);
			try {
				validateOnThreads(pool, users, interfaces); // opens the pool's connections
				for (int run = 0; run < RUNS; run++) {
					long start = System.nanoTime();
					validateOnThreads(pool, users, interfaces);
					totals[run] = (System.nanoTime() - start) / 1e6;
				}
			} finally {
				pool.shutdown();
			}
		}
		Arrays.sort(totals);
		return new Row(interfaces.size(), "on " + threads + " threads", totals, null, null, null);
	}

	private static void validateOnThreads(ExecutorService pool, DataSource dataSource, List<Class<?>> interfaces)
			throws Exception {
		List<Future<?>> done = new ArrayList<>();
		for (Class<?> type : interfaces) {
			done.add(pool.submit(() -> PlsqlPackages.validate(PlsqlPackages.create(type, dataSource))));
		}
		for (Future<?> future : done) {
			future.get();
		}
	}

	/** The interfaces of packages {@code PKG_1} to {@code PKG_count}, compiled from their specs and loaded. */
	private static List<Class<?>> compile(int count) throws Exception {
		Path root = Path.of("target", "validation-at-scale");
		Path sources = root.resolve("src").resolve(GENERATED.replace('.', '/'));
		Path classes = root.resolve("classes");
		Files.createDirectories(sources);
		Files.createDirectories(classes);
		List<String> files = new ArrayList<>();
		Path address = sources.resolve("Address.java");
		Files.writeString(address, "package " + GENERATED
				+ ";\npublic record Address(String street, java.math.BigDecimal num) {}\n");
		files.add(address.toString());
		for (int p = 1; p <= count; p++) {
			Path file = sources.resolve("Pkg" + p + ".java");
			Files.writeString(file, javaOf(p));
			files.add(file.toString());
		}
		JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
		List<String> arguments = new ArrayList<>(List.of("-d", classes.toString(), "-cp",
				System.getProperty("java.class.path"), "-proc:none", "-nowarn"));
		arguments.addAll(files);
		if (javac.run(null, null, null, arguments.toArray(String[]::new)) != 0) {
			throw new IllegalStateException("the generated interfaces do not compile: see the output above");
		}
		ClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() },
				ValidationAtScaleReport.class.getClassLoader());
		List<Class<?>> interfaces = new ArrayList<>();
		for (int p = 1; p <= count; p++) {
			interfaces.add(loader.loadClass(GENERATED + ".Pkg" + p));
		}
		return interfaces;
	}

	/** The interface of package {@code p}, a method per routine of {@link ErpDictionary#spec}. */
	static String javaOf(int p) {
		StringBuilder java = new StringBuilder("package " + GENERATED + ";\n\n@io.github.rponte.penitent.PlsqlPackage(\"PKG_"
				+ p + "\")\npublic interface Pkg" + p + " {\n\n\trecord Rec(java.math.BigDecimal id, String name) {\n\t}\n");
		Matcher routine = ROUTINE.matcher(ErpDictionary.spec(p));
		while (routine.find()) {
			boolean function = routine.group(4) != null;
			List<String> parameters = new ArrayList<>();
			for (String parameter : routine.group(3).split(", ")) {
				String[] parts = parameter.split(" ");
				boolean out = parts.length == 3;
				String type = JAVA_TYPES.get(parts[parts.length - 1]);
				parameters.add((out ? "io.github.rponte.penitent.PlsqlOut<" + type + ">" : type) + " " + parts[0]);
			}
			java.append("\n\t@io.github.rponte.penitent.PlsqlRoutine(\"ROUTINE_").append(routine.group(2))
					.append("\")\n\t").append(function ? "java.math.BigDecimal" : "void").append(" routine")
					.append(routine.group(2)).append('(').append(String.join(", ", parameters)).append(");\n");
		}
		return java.append("}\n").toString();
	}

	private static String table(String version, ErpDictionary.Size size, ErpDictionary.Build build, List<Row> rows) {
		StringBuilder table = new StringBuilder(String.format(Locale.ROOT,
				"Oracle %s (%s), driver %s, %d runs each, after one that warms the JVM and the shared pool%n%n"
						+ "Dictionary: %s; %s%n%n",
				version, DATABASE_IMAGE, new oracle.jdbc.OracleDriver().getMajorVersion(), RUNS, size, build));
		table.append("| Interfaces | How | Total p50 | Total max | Per interface p50 | p90 | max | Queries |"
				+ " Round trips |\n|---|---|---|---|---|---|---|---|---|\n");
		for (Row row : rows) {
			double[] each = row.eachMillis();
			table.append(String.format(Locale.ROOT, "| %d | %s | %.0f ms | %.0f ms | %s | %s | %s | %s | %s |%n",
					row.interfaces(), row.how(), percentile(row.totalMillis(), 50),
					row.totalMillis()[row.totalMillis().length - 1],
					each == null ? "" : String.format(Locale.ROOT, "%.1f ms", percentile(each, 50)),
					each == null ? "" : String.format(Locale.ROOT, "%.1f ms", percentile(each, 90)),
					each == null ? "" : String.format(Locale.ROOT, "%.1f ms", each[each.length - 1]),
					row.cost() == null ? "" : String.valueOf(row.cost().count()),
					row.cost() == null ? "" : row.cost().roundTrips() < 0 ? "n/a" : String.valueOf(row.cost().roundTrips())));
		}
		table.append("\nThe queries of validating them one after another, by the view they read:\n\n| Interfaces |");
		List<Row> measured = rows.stream().filter(row -> row.cost() != null).toList();
		Map<String, Map<Integer, Integer>> views = new TreeMap<>();
		for (Row row : measured) {
			table.append(' ').append(row.interfaces()).append(" |");
			row.cost().byView().forEach((view, queries) -> views.computeIfAbsent(view, v -> new TreeMap<>())
					.put(row.interfaces(), queries));
		}
		table.append("\n|---|").append("---|".repeat(measured.size())).append('\n');
		views.forEach((view, byCount) -> {
			table.append("| ").append(view).append(" |");
			for (Row row : measured) {
				table.append(' ').append(byCount.getOrDefault(row.interfaces(), 0)).append(" |");
			}
			table.append('\n');
		});
		table.append("\nFrom the shared pool, per execution, over the runs one after another:\n\n"
				+ "| Interfaces | Query | SQL_ID | Plan hash | Executions | Rows | Time | Buffer gets | Disk reads |\n"
				+ "|---|---|---|---|---|---|---|---|---|\n");
		for (Row row : measured) {
			row.cursors().forEach((cursor, stats) -> table.append(String.format(Locale.ROOT,
					"| %d | %s | %s | %d | %d | %.1f | %.0f µs | %.0f | %.1f |%n", row.interfaces(),
					DictionaryProfiler.viewOf(stats.sql()), cursor.sqlId() + (cursor.child() > 0 ? " #" + cursor.child() : ""),
					stats.planHash(), stats.executions(), (double) stats.rows() / stats.executions(),
					(double) stats.micros() / stats.executions(), (double) stats.bufferGets() / stats.executions(),
					(double) stats.diskReads() / stats.executions())));
		}
		return table.toString();
	}

	private static int[] ints(String list) {
		return Arrays.stream(list.split(",")).map(String::trim).mapToInt(Integer::parseInt).toArray();
	}

	private static double percentile(double[] sorted, double p) {
		int index = (int) Math.ceil(p / 100 * sorted.length) - 1;
		return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
	}
}
