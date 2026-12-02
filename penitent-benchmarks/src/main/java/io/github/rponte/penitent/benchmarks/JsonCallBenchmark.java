package io.github.rponte.penitent.benchmarks;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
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

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import oracle.jdbc.pool.OracleDataSource;

/**
 * A call with Oracle's JSON type, against {@link FakeJdbc} as {@link CallBenchmark}'s (#243): with driver 19, which
 * does not know the type, an {@code IN} and a return value convert in the database in a direct call, and an
 * {@code IN OUT} goes through an anonymous block with a JSON variable (#238); with driver 23, the type's own bind. The
 * routines are described against a real Oracle 23ai, then each call runs on a driver that reports 19 or 23.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class JsonCallBenchmark {

	@PlsqlPackage("BENCH_JSON_PKG")
	public interface Docs {

		String echo(String pDoc);

		void wrap(PlsqlOut<String> pDoc);
	}

	private static final String SENT = "{\"id\":7,\"sku\":\"SKU-7\",\"price\":19.9}";
	private static final String WRAPPED = "{\"wrapped\":" + SENT + "}";

	private Docs driver19;
	private Docs driver23;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(CallBenchmark.required("BENCH_URL"));
		oracle.setUser(CallBenchmark.required("BENCH_USER"));
		oracle.setPassword(CallBenchmark.required("BENCH_PASSWORD"));
		try (Connection c = oracle.getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE OR REPLACE PACKAGE bench_json_pkg AS FUNCTION echo(p_doc JSON) RETURN JSON;"
					+ " PROCEDURE wrap(p_doc IN OUT JSON); END;");
			s.execute("CREATE OR REPLACE PACKAGE BODY bench_json_pkg AS"
					+ " FUNCTION echo(p_doc JSON) RETURN JSON IS BEGIN RETURN p_doc; END;"
					+ " PROCEDURE wrap(p_doc IN OUT JSON) IS BEGIN"
					+ " p_doc := JSON('{\"wrapped\":' || JSON_SERIALIZE(p_doc) || '}'); END; END;");
		}
		driver19 = docs(oracle, 19);
		driver23 = docs(oracle, 23);

		// on the fake, each call gives what it gives on Oracle: a benchmark never measures a call that failed
		CallBenchmark.requireEqual(SENT, echoWithDriver19(), "echo with driver 19");
		CallBenchmark.requireEqual(SENT, echoWithDriver23(), "echo with driver 23");
		CallBenchmark.requireEqual(WRAPPED, inOutWithDriver19(), "wrap's IN OUT with driver 19");
		CallBenchmark.requireEqual(WRAPPED, inOutWithDriver23(), "wrap's IN OUT with driver 23");
	}

	/** A proxy described against Oracle, every method, then on a fake driver that reports {@code driver}. */
	private static Docs docs(OracleDataSource oracle, int driver) {
		SwitchableDataSource dataSource = new SwitchableDataSource(oracle);
		Docs docs = PlsqlPackages.create(Docs.class, dataSource);
		docs.echo(SENT);
		docs.wrap(PlsqlOut.of(SENT));
		dataSource.useFake(new FakeJdbc((sql, position) -> sql.contains("ECHO") ? SENT : WRAPPED, driver));
		return docs;
	}

	/** Driver 19: {@code JSON(?)} and {@code JSON_SERIALIZE(...)} around a direct call. */
	@Benchmark
	public String echoWithDriver19() {
		return driver19.echo(SENT);
	}

	/** Driver 23: the type's own bind, a direct call. */
	@Benchmark
	public String echoWithDriver23() {
		return driver23.echo(SENT);
	}

	/** Driver 19: an anonymous block with a JSON variable (#238). */
	@Benchmark
	public String inOutWithDriver19() {
		PlsqlOut<String> doc = PlsqlOut.of(SENT);
		driver19.wrap(doc);
		return doc.get();
	}

	/** Driver 23: the type's own bind, a direct call. */
	@Benchmark
	public String inOutWithDriver23() {
		PlsqlOut<String> doc = PlsqlOut.of(SENT);
		driver23.wrap(doc);
		return doc.get();
	}
}
