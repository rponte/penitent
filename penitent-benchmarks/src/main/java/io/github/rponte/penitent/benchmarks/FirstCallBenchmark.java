package io.github.rponte.penitent.benchmarks;

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import javax.sql.DataSource;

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
import oracle.jdbc.pool.OracleDataSource;

/**
 * A method's first call (#516): the routine resolved and described from the dictionary, its types checked, its plan
 * built, and the call itself, against a real Oracle, apart from a warm call. Each invocation creates a new proxy, which
 * keeps nothing of the one before, and calls it once, in JMH's single-shot mode. The dictionary's round trips are part
 * of what a first call costs, and so of the measure; one connection, opened once, serves every call, so that opening
 * one is not.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 20)
@Measurement(iterations = 100)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class FirstCallBenchmark {

	@PlsqlPackage("BENCH_FIRST_PKG")
	public interface Scalar {

		BigDecimal priceOf(long pId);
	}

	/** BENCH_FIRST_ITEM_T: a NUMBER(10), a VARCHAR2(30) and a DATE. */
	public record Item(Long id, String name, LocalDateTime soldAt) {
	}

	@PlsqlPackage("BENCH_FIRST_PKG")
	public interface Composite {

		Item echoItem(Item p);
	}

	private static final BigDecimal PRICE = new BigDecimal("19.9");
	private static final Item ITEM = new Item(42L, "SKU-0042", LocalDateTime.of(2026, 12, 22, 10, 30, 15));

	private Connection connection;
	private DataSource oneConnection;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(CallBenchmark.required("BENCH_URL"));
		oracle.setUser(CallBenchmark.required("BENCH_USER"));
		oracle.setPassword(CallBenchmark.required("BENCH_PASSWORD"));
		connection = oracle.getConnection();
		try (Statement s = connection.createStatement()) {
			s.execute("CREATE OR REPLACE TYPE bench_first_item_t AS OBJECT (id NUMBER(10), name VARCHAR2(30),"
					+ " sold_at DATE)");
			s.execute("CREATE OR REPLACE PACKAGE bench_first_pkg AS FUNCTION price_of(p_id NUMBER) RETURN NUMBER;"
					+ " FUNCTION echo_item(p bench_first_item_t) RETURN bench_first_item_t; END;");
			s.execute("CREATE OR REPLACE PACKAGE BODY bench_first_pkg AS"
					+ " FUNCTION price_of(p_id NUMBER) RETURN NUMBER IS BEGIN RETURN 19.9; END;"
					+ " FUNCTION echo_item(p bench_first_item_t) RETURN bench_first_item_t IS BEGIN RETURN p; END; END;");
		}
		oneConnection = new OneConnection(connection);
		CallBenchmark.requireEqual(PRICE, scalar(), "priceOf");
		CallBenchmark.requireEqual(ITEM, composite(), "echoItem");
	}

	@TearDown(Level.Trial)
	public void closeOracle() throws SQLException {
		connection.close();
	}

	@Benchmark
	public BigDecimal scalar() {
		return PlsqlPackages.create(Scalar.class, oneConnection).priceOf(7);
	}

	@Benchmark
	public Item composite() {
		return PlsqlPackages.create(Composite.class, oneConnection).echoItem(ITEM);
	}

	/** One connection for every call, which a call's close leaves open, as a pool's would. */
	private static final class OneConnection implements DataSource {

		private final Connection kept;

		OneConnection(Connection connection) {
			kept = (Connection) Proxy.newProxyInstance(FirstCallBenchmark.class.getClassLoader(),
					new Class<?>[] { Connection.class }, (self, method, args) -> {
						if (method.getName().equals("close")) {
							return null;
						}
						try {
							return method.invoke(connection, args);
						} catch (java.lang.reflect.InvocationTargetException e) {
							throw e.getCause();
						}
					});
		}

		@Override
		public Connection getConnection() {
			return kept;
		}

		@Override
		public Connection getConnection(String username, String password) throws SQLException {
			throw new SQLFeatureNotSupportedException("the benchmarks use the DataSource's own user");
		}

		@Override
		public PrintWriter getLogWriter() {
			return null;
		}

		@Override
		public void setLogWriter(PrintWriter out) {
		}

		@Override
		public void setLoginTimeout(int seconds) {
		}

		@Override
		public int getLoginTimeout() {
			return 0;
		}

		@Override
		public Logger getParentLogger() throws SQLFeatureNotSupportedException {
			throw new SQLFeatureNotSupportedException();
		}

		@Override
		public <T> T unwrap(Class<T> type) throws SQLException {
			throw new SQLException("not a wrapper");
		}

		@Override
		public boolean isWrapperFor(Class<?> type) {
			return false;
		}
	}
}
