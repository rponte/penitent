package io.github.rponte.penitent.benchmarks;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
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

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import oracle.jdbc.OracleTypes;
import oracle.jdbc.pool.OracleDataSource;

/**
 * A scalar of each family of Oracle type, sent and read back by one call, and an {@code IN OUT} (#516): the paths of
 * architecture decision 0002, measured before its migration. Each function returns what it takes; each procedure
 * {@code take_} only takes a value, of a Java type the functions do not send: the side step 2c changes (#580). The fake driver
 * answers each output with what Oracle's own driver gave for it against the database, captured as the benchmark
 * starts, so that the library reads the driver's own objects, a {@code TIMESTAMPTZ} or an {@code INTERVALDS}.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = { "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC" })
public class ScalarTypesBenchmark {

	@PlsqlPackage("BENCH_TYPES_PKG")
	public interface Types {

		BigDecimal echoNumber(BigDecimal p);

		String echoText(String p);

		LocalDateTime echoDate(LocalDateTime p);

		OffsetDateTime echoTimestampTz(OffsetDateTime p);

		Duration echoInterval(Duration p);

		Boolean echoBoolean(Boolean p);

		void bump(PlsqlOut<BigDecimal> p);

		// sent only, the side step 2c of decision 0002 changes (#580): each procedure takes its value

		void takeLong(Long p);

		void takeTimestamp(java.sql.Timestamp p);

		void takeRaw(byte[] p);

		void takeBinaryDouble(Double p);

		void takeEnum(Status p);
	}

	public enum Status {
		ACTIVE, SUSPENDED
	}

	private static final BigDecimal NUMBER = new BigDecimal("19.9");
	private static final String TEXT = "SKU-0042";
	private static final LocalDateTime DATE = LocalDateTime.of(2026, 12, 22, 10, 30, 15);
	private static final OffsetDateTime TIMESTAMP_TZ = OffsetDateTime.parse("2026-12-22T10:30:15.123456-03:00");
	private static final Duration INTERVAL = Duration.ofHours(26).plusMillis(150);
	private static final Long LONG = 4_200_000_042L;
	private static final java.sql.Timestamp TIMESTAMP = java.sql.Timestamp.valueOf(DATE);
	private static final byte[] RAW = { 0x0A, 0x1B, 0x2C, 0x3D, 0x4E, 0x5F, 0x60, 0x71 };
	private static final Double BINARY_DOUBLE = 0.1d;

	private Types types;
	private Connection oracleConnection;

	@Setup
	public void setUp() throws SQLException {
		OracleDataSource oracle = new OracleDataSource();
		oracle.setURL(CallBenchmark.required("BENCH_URL"));
		oracle.setUser(CallBenchmark.required("BENCH_USER"));
		oracle.setPassword(CallBenchmark.required("BENCH_PASSWORD"));
		oracleConnection = oracle.getConnection();
		try (Statement s = oracleConnection.createStatement()) {
			s.execute("CREATE OR REPLACE PACKAGE bench_types_pkg AS"
					+ " FUNCTION echo_number(p NUMBER) RETURN NUMBER;"
					+ " FUNCTION echo_text(p VARCHAR2) RETURN VARCHAR2;"
					+ " FUNCTION echo_date(p DATE) RETURN DATE;"
					+ " FUNCTION echo_timestamp_tz(p TIMESTAMP WITH TIME ZONE) RETURN TIMESTAMP WITH TIME ZONE;"
					+ " FUNCTION echo_interval(p INTERVAL DAY TO SECOND) RETURN INTERVAL DAY TO SECOND;"
					+ " FUNCTION echo_boolean(p BOOLEAN) RETURN BOOLEAN;"
					+ " PROCEDURE bump(p IN OUT NUMBER);"
					+ " PROCEDURE take_long(p NUMBER); PROCEDURE take_timestamp(p DATE); PROCEDURE take_raw(p RAW);"
					+ " PROCEDURE take_binary_double(p BINARY_DOUBLE); PROCEDURE take_enum(p VARCHAR2); END;");
			s.execute("CREATE OR REPLACE PACKAGE BODY bench_types_pkg AS"
					+ " FUNCTION echo_number(p NUMBER) RETURN NUMBER IS BEGIN RETURN p; END;"
					+ " FUNCTION echo_text(p VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN p; END;"
					+ " FUNCTION echo_date(p DATE) RETURN DATE IS BEGIN RETURN p; END;"
					+ " FUNCTION echo_timestamp_tz(p TIMESTAMP WITH TIME ZONE) RETURN TIMESTAMP WITH TIME ZONE IS"
					+ " BEGIN RETURN p; END;"
					+ " FUNCTION echo_interval(p INTERVAL DAY TO SECOND) RETURN INTERVAL DAY TO SECOND IS"
					+ " BEGIN RETURN p; END;"
					+ " FUNCTION echo_boolean(p BOOLEAN) RETURN BOOLEAN IS BEGIN RETURN p; END;"
					+ " PROCEDURE bump(p IN OUT NUMBER) IS BEGIN p := p + 1; END;"
					+ " PROCEDURE take_long(p NUMBER) IS BEGIN NULL; END;"
					+ " PROCEDURE take_timestamp(p DATE) IS BEGIN NULL; END;"
					+ " PROCEDURE take_raw(p RAW) IS BEGIN NULL; END;"
					+ " PROCEDURE take_binary_double(p BINARY_DOUBLE) IS BEGIN NULL; END;"
					+ " PROCEDURE take_enum(p VARCHAR2) IS BEGIN NULL; END; END;");
		}
		SwitchableDataSource dataSource = new SwitchableDataSource(oracle);
		types = PlsqlPackages.create(Types.class, dataSource);
		// described and checked against Oracle, every method, as on a warm application
		requireEqual(NUMBER, types.echoNumber(NUMBER), "echoNumber on Oracle");
		requireEqual(TEXT, types.echoText(TEXT), "echoText on Oracle");
		requireEqual(DATE, types.echoDate(DATE), "echoDate on Oracle");
		requireEqual(TIMESTAMP_TZ, types.echoTimestampTz(TIMESTAMP_TZ), "echoTimestampTz on Oracle");
		requireEqual(INTERVAL, types.echoInterval(INTERVAL), "echoInterval on Oracle");
		requireEqual(true, types.echoBoolean(true), "echoBoolean on Oracle");
		requireEqual(NUMBER.add(BigDecimal.ONE), bumped(), "bump on Oracle");
		types.takeLong(LONG);
		types.takeTimestamp(TIMESTAMP);
		types.takeRaw(RAW);
		types.takeBinaryDouble(BINARY_DOUBLE);
		types.takeEnum(Status.SUSPENDED);

		// the driver's own objects for each output, as the library reads them from it
		Map<String, Object> answers = new LinkedHashMap<>();
		answers.put("ECHO_NUMBER", NUMBER);
		answers.put("ECHO_TEXT", TEXT);
		answers.put("ECHO_DATE", DATE);
		answers.put("ECHO_TIMESTAMP_TZ", driverValue("echo_timestamp_tz", "TIMESTAMP '2026-12-22 10:30:15.123456 -03:00'",
				OracleTypes.TIMESTAMPTZ));
		answers.put("ECHO_INTERVAL", driverValue("echo_interval", "INTERVAL '1 02:00:00.150' DAY TO SECOND",
				OracleTypes.INTERVALDS));
		answers.put("ECHO_BOOLEAN", Boolean.TRUE);
		answers.put("BUMP", NUMBER.add(BigDecimal.ONE));
		dataSource.useFake(new FakeJdbc((sql, position) -> answers.entrySet().stream()
				.filter(answer -> sql.contains(answer.getKey())).findFirst().orElseThrow().getValue()));

		// on the fake, each call gives what it gives on Oracle: a benchmark never measures a call that failed
		requireEqual(NUMBER, echoNumber(), "echoNumber");
		requireEqual(TEXT, echoText(), "echoText");
		requireEqual(DATE, echoDate(), "echoDate");
		requireEqual(TIMESTAMP_TZ, echoTimestampTz(), "echoTimestampTz");
		requireEqual(INTERVAL, echoInterval(), "echoInterval");
		requireEqual(true, echoBoolean(), "echoBoolean");
		requireEqual(NUMBER.add(BigDecimal.ONE), inOut(), "bump");
	}

	@TearDown(Level.Trial)
	public void closeOracle() throws SQLException {
		oracleConnection.close();
	}

	/** What Oracle's driver gives for {@code function}'s result of {@code literal}, read as {@code type}. */
	private Object driverValue(String function, String literal, int type) throws SQLException {
		try (CallableStatement call = oracleConnection.prepareCall(
				"{? = call bench_types_pkg." + function + "(" + literal + ")}")) {
			call.registerOutParameter(1, type);
			call.execute();
			return call.getObject(1);
		}
	}

	private static void requireEqual(Object expected, Object actual, String what) {
		CallBenchmark.requireEqual(expected, actual, what);
	}

	private BigDecimal bumped() {
		PlsqlOut<BigDecimal> value = PlsqlOut.of(NUMBER);
		types.bump(value);
		return value.get();
	}

	@Benchmark
	public BigDecimal echoNumber() {
		return types.echoNumber(NUMBER);
	}

	@Benchmark
	public String echoText() {
		return types.echoText(TEXT);
	}

	@Benchmark
	public LocalDateTime echoDate() {
		return types.echoDate(DATE);
	}

	@Benchmark
	public OffsetDateTime echoTimestampTz() {
		return types.echoTimestampTz(TIMESTAMP_TZ);
	}

	@Benchmark
	public Duration echoInterval() {
		return types.echoInterval(INTERVAL);
	}

	@Benchmark
	public Boolean echoBoolean() {
		return types.echoBoolean(true);
	}

	@Benchmark
	public BigDecimal inOut() {
		return bumped();
	}

	@Benchmark
	public void takeLong() {
		types.takeLong(LONG);
	}

	@Benchmark
	public void takeTimestamp() {
		types.takeTimestamp(TIMESTAMP);
	}

	@Benchmark
	public void takeRaw() {
		types.takeRaw(RAW);
	}

	@Benchmark
	public void takeBinaryDouble() {
		types.takeBinaryDouble(BINARY_DOUBLE);
	}

	@Benchmark
	public void takeEnum() {
		types.takeEnum(Status.SUSPENDED);
	}

	/**
	 * A value of each family, sent and read in one operation: in one fork, as an application calls routines of many
	 * types, so that the JIT sees each call site with every family behind it. Each benchmark above runs in a fork of
	 * its own, with one family, whose profile is nearly monomorphic and hides a megamorphic call (#582).
	 */
	@Benchmark
	public void mixedFamilies(org.openjdk.jmh.infra.Blackhole hole) {
		hole.consume(types.echoNumber(NUMBER));
		hole.consume(types.echoText(TEXT));
		hole.consume(types.echoDate(DATE));
		hole.consume(types.echoTimestampTz(TIMESTAMP_TZ));
		hole.consume(types.echoInterval(INTERVAL));
		hole.consume(types.echoBoolean(Boolean.TRUE));
		types.takeLong(LONG);
		types.takeTimestamp(TIMESTAMP);
		types.takeRaw(RAW);
		types.takeBinaryDouble(BINARY_DOUBLE);
		types.takeEnum(Status.SUSPENDED);
	}
}
