package io.github.rponte.penitent.benchmarks;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import oracle.jdbc.pool.OracleDataSource;

/**
 * A call's own cost (#160), against {@link FakeJdbc}: the routines are described against a real Oracle, then each
 * call runs on a driver that does nothing. {@link #jdbc} is the same work done with JDBC by hand on the same fake, the
 * floor under the library's cost. Run with {@code scripts/benchmark.sh}, which starts the database; with
 * {@code -prof gc} for the allocation per call.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class CallBenchmark {

	/** The fixture's package, bound by position, the default. */
	@PlsqlPackage("BENCH_PKG")
	public interface Products {

		BigDecimal priceOf(long id);

		void addProduct(String sku, BigDecimal price, PlsqlOut<Long> id);

		List<Product> products();
	}

	/** The same package, bound by name. */
	@PlsqlPackage(value = "BENCH_PKG", bind = PlsqlBind.BY_NAME)
	public interface ProductsByName {

		BigDecimal priceOf(long pId);
	}

	public record Product(Long id, String sku, BigDecimal price) {
	}

	private static final String PRICE_OF = "{? = call BENCH_PKG.PRICE_OF(P_ID => ?)}";
	private static final BigDecimal PRICE = new BigDecimal("19.90");
	private static final List<FakeJdbc.Column> COLUMNS = List.of(new FakeJdbc.Column("ID", Types.NUMERIC, "NUMBER"),
			new FakeJdbc.Column("SKU", Types.VARCHAR, "VARCHAR2"), new FakeJdbc.Column("PRICE", Types.NUMERIC, "NUMBER"));
	private static final List<Object[]> ROWS = rows(10);

	private Products products;
	private ProductsByName productsByName;
	private Connection fakeConnection;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(required("BENCH_URL"));
		oracle.setUser(required("BENCH_USER"));
		oracle.setPassword(required("BENCH_PASSWORD"));
		try (Connection c = oracle.getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE OR REPLACE PACKAGE bench_pkg AS FUNCTION price_of(p_id NUMBER) RETURN NUMBER;"
					+ " PROCEDURE add_product(p_sku VARCHAR2, p_price NUMBER, p_id OUT NUMBER);"
					+ " FUNCTION products RETURN SYS_REFCURSOR; END;");
			s.execute("CREATE OR REPLACE PACKAGE BODY bench_pkg AS"
					+ " FUNCTION price_of(p_id NUMBER) RETURN NUMBER IS BEGIN RETURN 19.90; END;"
					+ " PROCEDURE add_product(p_sku VARCHAR2, p_price NUMBER, p_id OUT NUMBER) IS BEGIN p_id := 42; END;"
					+ " FUNCTION products RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN OPEN c FOR"
					+ " SELECT LEVEL id, 'SKU-' || LEVEL sku, LEVEL * 1.5 price FROM dual CONNECT BY LEVEL <= 10;"
					+ " RETURN c; END; END;");
		}
		SwitchableDataSource dataSource = new SwitchableDataSource(oracle);
		products = PlsqlPackages.create(Products.class, dataSource);
		productsByName = PlsqlPackages.create(ProductsByName.class, dataSource);
		// described and checked against Oracle, every method, as on a warm application
		products.priceOf(1);
		products.addProduct("SKU-1", PRICE, new PlsqlOut<>());
		products.products();
		productsByName.priceOf(1);

		FakeJdbc fake = new FakeJdbc((sql, position) -> {
			if (sql.contains("PRICE_OF")) {
				return PRICE;
			}
			if (sql.contains("ADD_PRODUCT")) {
				return BigDecimal.valueOf(42);
			}
			return FakeJdbc.cursor(COLUMNS, ROWS);
		});
		dataSource.useFake(fake);
		fakeConnection = fake.connection();
		// on the fake, each call gives what it gives on Oracle: a benchmark never measures a call that failed
		requireEqual(PRICE, products.priceOf(7), "priceOf");
		requireEqual(PRICE, productsByName.priceOf(7), "priceOf by name");
		requireEqual(42L, outParameter(), "addProduct's OUT");
		requireEqual(ROWS.size(), products.products().size(), "products' rows");
	}

	private static void requireEqual(Object expected, Object actual, String what) {
		if (!expected.equals(actual)) {
			throw new IllegalStateException(what + " on the fake driver gave " + actual + ", not " + expected);
		}
	}

	/** The floor: the same statement, bound and read by hand, on the same fake driver. */
	@Benchmark
	public Object jdbc() throws SQLException {
		try (CallableStatement statement = fakeConnection.prepareCall(PRICE_OF)) {
			statement.registerOutParameter(1, Types.NUMERIC);
			statement.setObject(2, 7L);
			statement.execute();
			return statement.getObject(1);
		}
	}

	@Benchmark
	public BigDecimal scalarByPosition() {
		return products.priceOf(7);
	}

	@Benchmark
	public BigDecimal scalarByName() {
		return productsByName.priceOf(7);
	}

	@Benchmark
	public Long outParameter() {
		PlsqlOut<Long> id = new PlsqlOut<>();
		products.addProduct("SKU-7", PRICE, id);
		return id.get();
	}

	@Benchmark
	public List<Product> cursorOfTenRows() {
		return products.products();
	}

	private static List<Object[]> rows(int count) {
		List<Object[]> rows = new ArrayList<>(count);
		for (int i = 1; i <= count; i++) {
			rows.add(new Object[] { BigDecimal.valueOf(i), "SKU-" + i, BigDecimal.valueOf(i).multiply(new BigDecimal("1.5")) });
		}
		return rows;
	}

	private static String required(String name) {
		String value = System.getenv(name);
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(name + " is not set: run the benchmarks with scripts/benchmark.sh");
		}
		return value;
	}
}
