package io.github.rponte.penitent.integration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A dictionary of an ERP's size, for {@link DictionaryReport} (#262): the schema {@value #APP} with thousands of
 * packages of 20 to 30 routines each, of 3 to 10 parameters, some overloaded, of scalar types, an OBJECT, a package
 * RECORD and {@code BOOLEAN}, and stand-alone functions; {@value #OTHER} with more packages, so that the dictionary
 * does not hold only what the application calls; and {@value #USER}, who calls them through {@code EXECUTE} grants and
 * private synonyms, as an application's user does. The dictionary's statistics are gathered, as a real database has.
 *
 * <p>Besides the generated packages, {@value #APP} holds {@link #ORDERS_API}, with a body, which
 * {@code DictionaryReport} calls and validates through {@code DictionaryReport.Orders}, and the stand-alone functions
 * {@code FN_1} to {@code FN_30}, which it validates through {@code DictionaryReport.Functions}.
 */
final class ErpDictionary {

	static final String APP = "ERP_APP";
	static final String OTHER = "ERP_OTHER";
	static final String USER = "APP_USER";

	/** How many stand-alone functions {@code DictionaryReport.Functions} calls, the fewest the schema may have. */
	static final int MEASURED_FUNCTIONS = 30;

	/** The package that {@code DictionaryReport.Orders} maps: 30 routines, 3 of them overloads of one name. */
	static final String ORDERS_API = """
			CREATE OR REPLACE PACKAGE orders_api AS
			  TYPE order_rec IS RECORD (id NUMBER, customer VARCHAR2(100), placed DATE);
			  FUNCTION find_order(p_id NUMBER) RETURN order_rec;
			  FUNCTION find_order(p_customer VARCHAR2, p_placed DATE) RETURN order_rec;
			  FUNCTION find_order(p_customer VARCHAR2, p_from DATE, p_to DATE) RETURN order_rec;
			  FUNCTION total(p_customer VARCHAR2, p_from DATE, p_to DATE) RETURN NUMBER;
			  FUNCTION ship_to(p_id NUMBER) RETURN address_t;
			  PROCEDURE place(p_customer VARCHAR2, p_amount NUMBER, p_note CLOB, p_id OUT NUMBER);
			  PROCEDURE change_address(p_id NUMBER, p_address address_t);
			  PROCEDURE cancel(p_id NUMBER, p_reason VARCHAR2, p_at TIMESTAMP);
			  FUNCTION is_open(p_id NUMBER) RETURN BOOLEAN;
			  PROCEDURE set_priority(p_id NUMBER, p_urgent BOOLEAN);
			  FUNCTION status(p_id NUMBER) RETURN VARCHAR2;
			  FUNCTION status(p_customer VARCHAR2, p_placed DATE) RETURN VARCHAR2;
			  FUNCTION note(p_id NUMBER) RETURN CLOB;
			  PROCEDURE add_note(p_id NUMBER, p_note CLOB);
			  FUNCTION placed_at(p_id NUMBER) RETURN TIMESTAMP;
			  FUNCTION due_on(p_id NUMBER, p_days NUMBER) RETURN DATE;
			  PROCEDURE add_item(p_id NUMBER, p_product VARCHAR2, p_quantity NUMBER, p_price NUMBER);
			  PROCEDURE remove_item(p_id NUMBER, p_product VARCHAR2);
			  FUNCTION item_count(p_id NUMBER) RETURN NUMBER;
			  FUNCTION discount(p_id NUMBER, p_percent NUMBER, p_reason VARCHAR2) RETURN NUMBER;
			  PROCEDURE apply_tax(p_id NUMBER, p_rate NUMBER, p_region VARCHAR2, p_at DATE);
			  FUNCTION invoice(p_id NUMBER) RETURN order_rec;
			  PROCEDURE copy_order(p_id NUMBER, p_customer VARCHAR2, p_new_id OUT NUMBER);
			  FUNCTION customer_of(p_id NUMBER) RETURN VARCHAR2;
			  PROCEDURE merge_orders(p_from NUMBER, p_into NUMBER, p_at TIMESTAMP);
			  FUNCTION weight(p_id NUMBER) RETURN NUMBER;
			  PROCEDURE ship(p_id NUMBER, p_address address_t, p_at TIMESTAMP, p_carrier VARCHAR2);
			  FUNCTION delivered(p_id NUMBER) RETURN BOOLEAN;
			  PROCEDURE archive(p_before DATE, p_count OUT NUMBER);
			  FUNCTION summary(p_customer VARCHAR2, p_from DATE, p_to DATE, p_open BOOLEAN) RETURN CLOB;
			END orders_api;""";

	private static final Pattern FUNCTION = Pattern.compile("(?m)^(\\s*FUNCTION .* RETURN (\\w+));$");
	private static final Pattern PROCEDURE = Pattern.compile("(?m)^(\\s*PROCEDURE .*);$");

	private static final String[] TYPES = { "NUMBER", "VARCHAR2", "DATE", "TIMESTAMP", "CLOB", "address_t", "rec_t",
			"BOOLEAN" };

	/** The sizes of the dictionary: packages and stand-alone functions in {@value #APP}, packages in {@value #OTHER}. */
	record Size(int packages, int functions, int others) {

		Size {
			if (functions < MEASURED_FUNCTIONS) {
				throw new IllegalArgumentException("at least " + MEASURED_FUNCTIONS + " stand-alone functions: " + functions);
			}
		}

		@Override
		public String toString() {
			return String.format(Locale.ROOT, "%,d packages and %,d stand-alone functions in %s, %,d packages in %s",
					packages, functions, APP, others, OTHER);
		}
	}

	/**
	 * What building took, in seconds, why the dictionary's statistics could not be gathered, or {@code null}, and how many
	 * arguments {@value #USER} sees in {@code ALL_ARGUMENTS}.
	 */
	record Build(double compile, double grants, double statistics, String statisticsRefused, long argumentsSeen) {

		double total() {
			return compile + grants + statistics;
		}

		@Override
		public String toString() {
			return String.format(Locale.ROOT,
					"built in %.0f s: compiled in %.0f s, granted in %.0f s, statistics %s; %s sees %,d arguments",
					total(), compile, grants,
					statisticsRefused == null ? String.format(Locale.ROOT, "gathered in %.0f s", statistics)
							: "not gathered (" + statisticsRefused + ")",
					USER, argumentsSeen);
		}
	}

	private ErpDictionary() {
	}

	/** Builds the dictionary, compiling on {@code threads} connections at once. */
	static Build build(Size size, int threads) throws Exception {
		String privileges = "CREATE SESSION, CREATE PROCEDURE, CREATE TYPE, CREATE SYNONYM";
		OracleIntegrationTest.createUser(APP, privileges);
		OracleIntegrationTest.createUser(OTHER, privileges);
		OracleIntegrationTest.createUser(USER, "CREATE SESSION, CREATE SYNONYM");

		long start = System.nanoTime();
		try (Connection app = OracleIntegrationTest.connectionAs(APP);
				Connection other = OracleIntegrationTest.connectionAs(OTHER)) {
			for (Connection owner : List.of(app, other)) {
				execute(owner, "CREATE OR REPLACE TYPE address_t AS OBJECT (street VARCHAR2(100), num NUMBER)");
			}
			execute(app, ORDERS_API);
			execute(app, body(ORDERS_API));
			failOnErrors(app);
		}
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Future<?>> done = new ArrayList<>();
			for (int thread = 0; thread < threads; thread++) {
				int first = thread;
				done.add(pool.submit(() -> compile(APP, size.packages(), size.functions(), first, threads)));
				done.add(pool.submit(() -> compile(OTHER, size.others(), 0, first, threads)));
			}
			for (Future<?> future : done) {
				future.get();
			}
		} finally {
			pool.shutdown();
		}
		double compile = seconds(start);

		start = System.nanoTime();
		try (Connection admin = OracleIntegrationTest.adminConnection()) {
			execute(admin, """
					BEGIN
					  FOR o IN (SELECT owner, object_name FROM dba_objects
					             WHERE owner IN ('%s', '%s') AND object_type IN ('PACKAGE', 'FUNCTION', 'TYPE')) LOOP
					    EXECUTE IMMEDIATE 'GRANT EXECUTE ON ' || o.owner || '.' || o.object_name || ' TO %s';
					  END LOOP;
					END;""".formatted(APP, OTHER, USER));
		}
		try (Connection user = OracleIntegrationTest.connectionAs(USER)) {
			execute(user, "CREATE SYNONYM orders_api FOR " + APP + ".orders_api");
			execute(user, "BEGIN FOR i IN 1 .. " + size.functions() + " LOOP EXECUTE IMMEDIATE 'CREATE SYNONYM fn_' || i"
					+ " || ' FOR " + APP + ".fn_' || i; END LOOP; END;");
		}
		double grants = seconds(start);

		start = System.nanoTime();
		String statisticsRefused = null;
		try (Connection admin = OracleIntegrationTest.adminConnection()) {
			execute(admin, "BEGIN DBMS_STATS.GATHER_DICTIONARY_STATS; END;");
		} catch (SQLException e) {
			// as on the Autonomous Database, which keeps the dictionary's statistics itself, and refuses them, and SYS's
			statisticsRefused = firstLine(e);
		}
		double statistics = seconds(start);

		try (Connection user = OracleIntegrationTest.connectionAs(USER);
				Statement statement = user.createStatement();
				ResultSet rs = statement.executeQuery("SELECT count(*) FROM all_arguments")) {
			rs.next();
			return new Build(compile, grants, statistics, statisticsRefused, rs.getLong(1));
		}
	}

	/** The packages, and the functions, of {@code owner} whose number modulo {@code step} is {@code first}. */
	private static Void compile(String owner, int packages, int functions, int first, int step) throws SQLException {
		try (Connection connection = OracleIntegrationTest.connectionAs(owner)) {
			for (int p = first + 1; p <= packages; p += step) {
				execute(connection, spec(p));
			}
			for (int f = first + 1; f <= functions; f += step) {
				execute(connection, "CREATE OR REPLACE FUNCTION fn_" + f
						+ "(p_a NUMBER, p_b VARCHAR2, p_c DATE) RETURN NUMBER IS BEGIN RETURN p_a; END;");
			}
		}
		return null;
	}

	/** The spec of package {@code p}: 20 to 30 routines, every 7th with 3 overloads, of 3 to 10 parameters. */
	static String spec(int p) {
		StringBuilder spec = new StringBuilder("CREATE OR REPLACE PACKAGE pkg_" + p + " AS\n"
				+ "  TYPE rec_t IS RECORD (id NUMBER, name VARCHAR2(100));\n");
		int routines = 20 + p % 11;
		for (int r = 1; r <= routines; r++) {
			int versions = r % 7 == 0 ? 3 : 1;
			for (int v = 0; v < versions; v++) {
				int parameters = 3 + (p + r + v) % 8;
				boolean function = r % 2 == 0;
				spec.append(function ? "  FUNCTION " : "  PROCEDURE ").append("routine_").append(r).append('(');
				for (int i = 1; i <= parameters; i++) {
					spec.append(i > 1 ? ", " : "").append("p_").append(i)
							.append(i == parameters && !function ? " OUT " : " ")
							.append(TYPES[(p + r + i + v) % TYPES.length]);
				}
				spec.append(')').append(function ? " RETURN NUMBER" : "").append(";\n");
			}
		}
		return spec.append("END;").toString();
	}

	/** A body for a package spec of one routine per line, whose functions return an unset variable of their type. */
	static String body(String spec) {
		String body = spec.replaceFirst("PACKAGE (\\w+) AS", "PACKAGE BODY $1 AS").replaceFirst("(?m)^\\s*TYPE .*\\n", "");
		Matcher functions = FUNCTION.matcher(body);
		// a VARCHAR2 without a length is a variable only from 23ai on
		body = functions.replaceAll(function -> Matcher.quoteReplacement(function.group(1) + " IS l "
				+ (function.group(2).equals("VARCHAR2") ? "VARCHAR2(4000)" : function.group(2))
				+ "; BEGIN RETURN l; END;"));
		return PROCEDURE.matcher(body).replaceAll("$1 IS BEGIN NULL; END;");
	}

	/** A PL/SQL unit that does not compile is created all the same, with a warning only: its errors fail the build. */
	private static void failOnErrors(Connection connection) throws SQLException {
		try (Statement statement = connection.createStatement();
				ResultSet rs = statement.executeQuery(
						"SELECT name, type, line, text FROM user_errors ORDER BY name, type, sequence")) {
			StringBuilder errors = new StringBuilder();
			while (rs.next()) {
				errors.append(String.format(Locale.ROOT, "%n%s %s, line %d: %s", rs.getString(1), rs.getString(2),
						rs.getInt(3), rs.getString(4).trim()));
			}
			if (!errors.isEmpty()) {
				throw new IllegalStateException("the ERP's dictionary does not compile:" + errors);
			}
		}
	}

	private static String firstLine(SQLException e) {
		return e.getMessage().lines().findFirst().orElse("").trim();
	}

	private static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}

	private static double seconds(long start) {
		return (System.nanoTime() - start) / 1e9;
	}
}
