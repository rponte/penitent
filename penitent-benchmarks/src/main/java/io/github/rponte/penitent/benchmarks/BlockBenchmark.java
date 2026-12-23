package io.github.rponte.penitent.benchmarks;

import java.math.BigDecimal;
import java.sql.SQLException;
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

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import oracle.jdbc.pool.OracleDataSource;

/**
 * An anonymous block's own cost, against {@link FakeJdbc}, as {@link CallBenchmark} measures a routine's: each block
 * runs once against a real Oracle, then on a driver that does nothing. Architecture decision 0003 runs a block on the
 * same plan as a routine (#550): these are its baseline.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class BlockBenchmark {

	public interface Blocks {

		@PlsqlBlock("begin :result := :a + :b; end;")
		BigDecimal plus(long a, BigDecimal b);

		@PlsqlBlock("begin :doubled := :a * 2; end;")
		void doubled(long a, PlsqlOut<Long> doubled);

		@PlsqlBlock("begin open :result for select level id, 'SKU-' || level sku, level * 1.5 price from dual"
				+ " connect by level <= 10; end;")
		List<CallBenchmark.Product> products();
	}

	private static final BigDecimal SUM = new BigDecimal("9.5");
	private static final List<FakeJdbc.Column> COLUMNS = List.of(new FakeJdbc.Column("ID", Types.NUMERIC, "NUMBER"),
			new FakeJdbc.Column("SKU", Types.VARCHAR, "VARCHAR2"), new FakeJdbc.Column("PRICE", Types.NUMERIC, "NUMBER"));
	private static final List<Object[]> ROWS = rows(10);

	private Blocks blocks;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(CallBenchmark.required("BENCH_URL"));
		oracle.setUser(CallBenchmark.required("BENCH_USER"));
		oracle.setPassword(CallBenchmark.required("BENCH_PASSWORD"));
		SwitchableDataSource dataSource = new SwitchableDataSource(oracle);
		blocks = PlsqlPackages.create(Blocks.class, dataSource);
		// checked and run against Oracle, every method, as on a warm application
		CallBenchmark.requireEqual(SUM, blocks.plus(7, new BigDecimal("2.5")), "plus on Oracle");
		CallBenchmark.requireEqual(14L, doubled(), "doubled on Oracle");
		CallBenchmark.requireEqual(ROWS.size(), blocks.products().size(), "products' rows on Oracle");

		FakeJdbc fake = new FakeJdbc((sql, position) -> {
			if (sql.contains(":a + :b") || sql.contains("? + ?")) {
				return SUM;
			}
			if (sql.contains("* 2")) {
				return BigDecimal.valueOf(14);
			}
			return FakeJdbc.cursor(COLUMNS, ROWS);
		});
		dataSource.useFake(fake);
		// on the fake, each call gives what it gives on Oracle: a benchmark never measures a call that failed
		CallBenchmark.requireEqual(SUM, scalarResult(), "plus");
		CallBenchmark.requireEqual(14L, doubled(), "doubled");
		CallBenchmark.requireEqual(ROWS.size(), cursorOfTenRows().size(), "products' rows");
	}

	@Benchmark
	public BigDecimal scalarResult() {
		return blocks.plus(7, new BigDecimal("2.5"));
	}

	@Benchmark
	public Long outParameter() {
		return doubled();
	}

	@Benchmark
	public List<CallBenchmark.Product> cursorOfTenRows() {
		return blocks.products();
	}

	private Long doubled() {
		PlsqlOut<Long> doubled = new PlsqlOut<>();
		blocks.doubled(7, doubled);
		return doubled.get();
	}

	private static List<Object[]> rows(int count) {
		List<Object[]> rows = new ArrayList<>(count);
		for (int i = 1; i <= count; i++) {
			rows.add(new Object[] { BigDecimal.valueOf(i), "SKU-" + i, BigDecimal.valueOf(i).multiply(new BigDecimal("1.5")) });
		}
		return rows;
	}
}
