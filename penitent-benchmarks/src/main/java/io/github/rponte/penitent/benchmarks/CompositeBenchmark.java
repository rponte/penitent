package io.github.rponte.penitent.benchmarks;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import oracle.jdbc.OracleTypes;
import oracle.jdbc.pool.OracleDataSource;

/**
 * An OBJECT, and a collection of 3 and of 1,000 numbers, sent and read back by one call (#516): the paths of a
 * {@code Struct} and of an {@code Array}, which architecture decision 0002 hands to each attribute's and element's type.
 * Oracle's own driver builds what is sent, as only it makes a type's descriptor, and the fake answers each output with
 * the {@code Struct} or the {@code Array} the driver gave for it against the database, captured as the benchmark starts.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class CompositeBenchmark {

	/** BENCH_ITEM_T: a NUMBER(10), a VARCHAR2(30) and a DATE. */
	public record Item(Long id, String name, LocalDateTime soldAt) {
	}

	@PlsqlPackage("BENCH_COMPOSITE_PKG")
	public interface Composites {

		Item echoItem(Item p);

		List<BigDecimal> echoFew(List<BigDecimal> p);

		List<BigDecimal> echoMany(List<BigDecimal> p);
	}

	private static final Item ITEM = new Item(42L, "SKU-0042", LocalDateTime.of(2026, 12, 22, 10, 30, 15));
	private static final List<BigDecimal> FEW = numbers(3);
	private static final List<BigDecimal> MANY = numbers(1_000);

	private Composites composites;
	private Connection oracleConnection;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(CallBenchmark.required("BENCH_URL"));
		oracle.setUser(CallBenchmark.required("BENCH_USER"));
		oracle.setPassword(CallBenchmark.required("BENCH_PASSWORD"));
		oracleConnection = oracle.getConnection();
		try (Statement s = oracleConnection.createStatement()) {
			s.execute("CREATE OR REPLACE TYPE bench_item_t AS OBJECT (id NUMBER(10), name VARCHAR2(30), sold_at DATE)");
			s.execute("CREATE OR REPLACE TYPE bench_numbers_t AS TABLE OF NUMBER");
			s.execute("CREATE OR REPLACE PACKAGE bench_composite_pkg AS"
					+ " FUNCTION echo_item(p bench_item_t) RETURN bench_item_t;"
					+ " FUNCTION echo_few(p bench_numbers_t) RETURN bench_numbers_t;"
					+ " FUNCTION echo_many(p bench_numbers_t) RETURN bench_numbers_t; END;");
			s.execute("CREATE OR REPLACE PACKAGE BODY bench_composite_pkg AS"
					+ " FUNCTION echo_item(p bench_item_t) RETURN bench_item_t IS BEGIN RETURN p; END;"
					+ " FUNCTION echo_few(p bench_numbers_t) RETURN bench_numbers_t IS BEGIN RETURN p; END;"
					+ " FUNCTION echo_many(p bench_numbers_t) RETURN bench_numbers_t IS BEGIN RETURN p; END; END;");
		}
		SwitchableDataSource dataSource = new SwitchableDataSource(oracle);
		composites = PlsqlPackages.create(Composites.class, dataSource);
		// described and checked against Oracle, every method, as on a warm application
		CallBenchmark.requireEqual(ITEM, composites.echoItem(ITEM), "echoItem on Oracle");
		CallBenchmark.requireEqual(FEW, composites.echoFew(FEW), "echoFew on Oracle");
		CallBenchmark.requireEqual(MANY, composites.echoMany(MANY), "echoMany on Oracle");

		// the driver's own Struct and Arrays, as the library reads them from it
		Object item = driverValue("echo_item", "bench_item_t(42, 'SKU-0042', TIMESTAMP '2026-12-22 10:30:15')",
				OracleTypes.STRUCT, "BENCH_ITEM_T");
		Object few = driverArray("echo_few", FEW);
		Object many = driverArray("echo_many", MANY);
		dataSource.useFake(new FakeJdbc((sql, position) -> sql.contains("ECHO_ITEM") ? item
				: sql.contains("ECHO_FEW") ? few : many).buildingWith(oracleConnection));

		// on the fake, each call gives what it gives on Oracle: a benchmark never measures a call that failed
		CallBenchmark.requireEqual(ITEM, objectAttributes(), "echoItem");
		CallBenchmark.requireEqual(FEW, collectionOfThree(), "echoFew");
		CallBenchmark.requireEqual(MANY, collectionOfThousand(), "echoMany");
	}

	@TearDown(Level.Trial)
	public void closeOracle() throws SQLException {
		oracleConnection.close();
	}

	/** What Oracle's driver gives for {@code function}'s result of {@code literal}, read as {@code type}. */
	private Object driverValue(String function, String literal, int type, String typeName) throws SQLException {
		try (CallableStatement call = oracleConnection.prepareCall(
				"{? = call bench_composite_pkg." + function + "(" + literal + ")}")) {
			call.registerOutParameter(1, type, typeName);
			call.execute();
			return call.getObject(1);
		}
	}

	/** What Oracle's driver gives for {@code function}'s result of {@code numbers}, sent as the driver's own Array. */
	private Object driverArray(String function, List<BigDecimal> numbers) throws SQLException {
		try (CallableStatement call = oracleConnection.prepareCall("{? = call bench_composite_pkg." + function + "(?)}")) {
			call.registerOutParameter(1, OracleTypes.ARRAY, "BENCH_NUMBERS_T");
			call.setArray(2, oracleConnection.unwrap(oracle.jdbc.OracleConnection.class)
					.createOracleArray("BENCH_NUMBERS_T", numbers.toArray()));
			call.execute();
			return call.getObject(1);
		}
	}

	private static List<BigDecimal> numbers(int count) {
		List<BigDecimal> numbers = new ArrayList<>(count);
		for (int i = 1; i <= count; i++) {
			numbers.add(BigDecimal.valueOf(i));
		}
		return List.copyOf(numbers);
	}

	@Benchmark
	public Item objectAttributes() {
		return composites.echoItem(ITEM);
	}

	@Benchmark
	public List<BigDecimal> collectionOfThree() {
		return composites.echoFew(FEW);
	}

	@Benchmark
	public List<BigDecimal> collectionOfThousand() {
		return composites.echoMany(MANY);
	}
}
