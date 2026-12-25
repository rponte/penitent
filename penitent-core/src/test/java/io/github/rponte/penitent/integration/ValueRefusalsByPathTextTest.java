package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * The whole text of each value refusal on each path a value takes, pinned in a reference file before step 2 of
 * decision 0002 builds where a value is as a {@code Where} (#572): {@code ValueRefusalsTextTest} pins each check's
 * words, with the place it is given; this, the place each path gives, and which check fires first on it. The paths: a
 * parameter, an {@code IN OUT}, an element of a collection, an attribute of an object type, an element of a collection
 * attribute, and a block's parameter.
 *
 * <p>Pinned on a database and a driver of release 23, as 23ai and 26ai are, where the dictionary names the types as
 * the file has them. A deliberate change regenerates the file, run with {@code -Dpenitent.refusals.update=true}.
 */
class ValueRefusalsByPathTextTest extends OracleIntegrationTest {

	private static final String REFERENCE = "value-refusals-by-path.txt";

	/** The object type's attributes, as one Java type each, and as others, to refuse each attribute's own way. */
	public record Obj(String vc, byte[] rw, BigDecimal n, BigDecimal i, Long bf, LocalDate d, Duration ds,
			List<String> names) {

		static Obj empty() {
			return new Obj(null, null, null, null, null, null, null, null);
		}
	}

	public record ObjOfDoubles(Double vc, byte[] rw, Double n, BigDecimal i, Long bf, LocalDate d, Duration ds,
			List<Double> names) {

		static ObjOfDoubles of(Double vc, Double n, List<Double> names) {
			return new ObjOfDoubles(vc, null, n, null, null, null, null, names);
		}
	}

	public record ObjOfTexts(String vc, byte[] rw, String n, BigDecimal i, Long bf, LocalDate d, Duration ds,
			List<String> names) {
	}

	@PlsqlPackage("VRP_PKG")
	interface Paths {
		@PlsqlRoutine("P_NUM") void number(BigDecimal p);

		@PlsqlRoutine("P_NUM") void number(Double p);

		@PlsqlRoutine("P_NUM") void number(String p);

		@PlsqlRoutine("P_NUM") void number(CharSequence p);

		@PlsqlRoutine("P_INT") void integer(BigDecimal p);

		@PlsqlRoutine("P_VC") void text(Double p);

		@PlsqlRoutine("P_VC") void text(String p);

		@PlsqlRoutine("P_BF") void binaryFloat(Long p);

		@PlsqlRoutine("P_DATE") void date(LocalDate p);

		@PlsqlRoutine("P_TSTZ") void timestampTz(ZonedDateTime p);

		@PlsqlRoutine("P_DS") void interval(Duration p);

		@PlsqlRoutine("P_DS") void interval(String p);

		@PlsqlRoutine("P_RAW") void raw(byte[] p);

		@PlsqlRoutine("P_NVC") void nationalText(String p);

		@PlsqlRoutine("IO_VC") void inOutLongText(PlsqlOut<String> p);

		@PlsqlRoutine("IO_NUM") void inOutNumber(PlsqlOut<BigDecimal> p);

		@PlsqlRoutine("IO_NUM") void inOutNumberOfDouble(PlsqlOut<Double> p);

		@PlsqlRoutine("IO_VC") void inOutText(PlsqlOut<Double> p);

		@PlsqlRoutine("F_NUM_T") void numbers(List<BigDecimal> t);

		@PlsqlRoutine("F_NUM_T") void numbersOfDouble(List<Double> t);

		@PlsqlRoutine("F_NUM_T") void numbersOfText(List<String> t);

		@PlsqlRoutine("F_INT_T") void integers(List<BigDecimal> t);

		@PlsqlRoutine("F_VC_T") void texts(List<String> t);

		@PlsqlRoutine("F_VC_T") void textsOfDouble(List<Double> t);

		@PlsqlRoutine("F_BF_T") void binaryFloats(List<Long> t);

		@PlsqlRoutine("F_DATE_T") void dates(List<LocalDate> t);

		@PlsqlRoutine("F_RAW_T") void raws(List<byte[]> t);

		@PlsqlRoutine("F_DS_T") void intervals(List<Duration> t);

		@PlsqlRoutine("F_OBJ") void object(Obj o);

		@PlsqlRoutine("F_OBJ") void objectOfDoubles(ObjOfDoubles o);

		@PlsqlRoutine("F_OBJ") void objectOfTexts(ObjOfTexts o);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := case when :value is null then 'n' else 'v' end; end;")
		String describe(BigDecimal value);

		@PlsqlBlock("begin :result := case when :value is null then 'n' else 'v' end; end;")
		String describe(LocalDate value);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE vrp_vc_t AS TABLE OF VARCHAR2(5)",
				"CREATE OR REPLACE TYPE vrp_num_t AS TABLE OF NUMBER",
				"CREATE OR REPLACE TYPE vrp_int_t AS TABLE OF INTEGER",
				"CREATE OR REPLACE TYPE vrp_bf_t AS TABLE OF BINARY_FLOAT",
				"CREATE OR REPLACE TYPE vrp_date_t AS TABLE OF DATE",
				"CREATE OR REPLACE TYPE vrp_raw_t AS TABLE OF RAW(4)",
				"CREATE OR REPLACE TYPE vrp_ds_t AS TABLE OF INTERVAL DAY(2) TO SECOND(3)",
				"CREATE OR REPLACE TYPE vrp_obj_t AS OBJECT (vc VARCHAR2(5), rw RAW(4), n NUMBER, i INTEGER,"
						+ " bf BINARY_FLOAT, d DATE, ds INTERVAL DAY(2) TO SECOND(3), names vrp_vc_t)",
				"CREATE OR REPLACE PACKAGE vrp_pkg AS PROCEDURE p_num(p NUMBER); PROCEDURE p_int(p PLS_INTEGER);"
						+ " PROCEDURE p_vc(p VARCHAR2); PROCEDURE p_bf(p BINARY_FLOAT); PROCEDURE p_date(p DATE);"
						+ " PROCEDURE p_tstz(p TIMESTAMP WITH TIME ZONE); PROCEDURE p_ds(p INTERVAL DAY TO SECOND);"
						+ " PROCEDURE p_raw(p RAW); PROCEDURE p_nvc(p NVARCHAR2); PROCEDURE io_num(p IN OUT NUMBER);"
						+ " PROCEDURE io_vc(p IN OUT VARCHAR2);"
						+ " PROCEDURE f_num_t(t vrp_num_t); PROCEDURE f_int_t(t vrp_int_t); PROCEDURE f_vc_t(t vrp_vc_t);"
						+ " PROCEDURE f_bf_t(t vrp_bf_t); PROCEDURE f_date_t(t vrp_date_t); PROCEDURE f_raw_t(t vrp_raw_t);"
						+ " PROCEDURE f_ds_t(t vrp_ds_t); PROCEDURE f_obj(o vrp_obj_t); END;",
				"CREATE OR REPLACE PACKAGE BODY vrp_pkg AS PROCEDURE p_num(p NUMBER) IS BEGIN NULL; END;"
						+ " PROCEDURE p_int(p PLS_INTEGER) IS BEGIN NULL; END; PROCEDURE p_vc(p VARCHAR2) IS BEGIN NULL; END;"
						+ " PROCEDURE p_bf(p BINARY_FLOAT) IS BEGIN NULL; END; PROCEDURE p_date(p DATE) IS BEGIN NULL; END;"
						+ " PROCEDURE p_tstz(p TIMESTAMP WITH TIME ZONE) IS BEGIN NULL; END;"
						+ " PROCEDURE p_ds(p INTERVAL DAY TO SECOND) IS BEGIN NULL; END;"
						+ " PROCEDURE p_raw(p RAW) IS BEGIN NULL; END; PROCEDURE p_nvc(p NVARCHAR2) IS BEGIN NULL; END;"
						+ " PROCEDURE io_num(p IN OUT NUMBER) IS BEGIN NULL; END;"
						+ " PROCEDURE io_vc(p IN OUT VARCHAR2) IS BEGIN NULL; END;"
						+ " PROCEDURE f_num_t(t vrp_num_t) IS BEGIN NULL; END; PROCEDURE f_int_t(t vrp_int_t) IS BEGIN NULL; END;"
						+ " PROCEDURE f_vc_t(t vrp_vc_t) IS BEGIN NULL; END; PROCEDURE f_bf_t(t vrp_bf_t) IS BEGIN NULL; END;"
						+ " PROCEDURE f_date_t(t vrp_date_t) IS BEGIN NULL; END; PROCEDURE f_raw_t(t vrp_raw_t) IS BEGIN NULL; END;"
						+ " PROCEDURE f_ds_t(t vrp_ds_t) IS BEGIN NULL; END; PROCEDURE f_obj(o vrp_obj_t) IS BEGIN NULL; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE vrp_pkg", "DROP TYPE vrp_obj_t", "DROP TYPE vrp_vc_t", "DROP TYPE vrp_num_t",
				"DROP TYPE vrp_int_t", "DROP TYPE vrp_bf_t", "DROP TYPE vrp_date_t", "DROP TYPE vrp_raw_t",
				"DROP TYPE vrp_ds_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("every value refusal on every path, whole, as pinned")
	void as_pinned() throws IOException, SQLException {
		try (Connection c = DATA_SOURCE.getConnection()) {
			DatabaseMetaData metadata = c.getMetaData();
			assumeTrue(metadata.getDatabaseMajorVersion() == 23 && metadata.getDriverMajorVersion() == 23,
					"pinned on a database and a driver of release 23");
		}
		List<String> lines = lines();
		if (Boolean.getBoolean("penitent.refusals.update")) {
			Path file = Path.of("src/test/resources", getClass().getPackageName().replace('.', '/'), REFERENCE);
			Files.createDirectories(file.getParent());
			Files.write(file, lines, StandardCharsets.UTF_8);
			return;
		}
		List<String> pinned;
		try (InputStream in = getClass().getResourceAsStream(REFERENCE)) {
			if (in == null) {
				fail(REFERENCE + " is missing: run with -Dpenitent.refusals.update=true to write it");
				return;
			}
			pinned = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
		List<String> changed = new ArrayList<>();
		for (int i = 0; i < Math.max(lines.size(), pinned.size()); i++) {
			String now = i < lines.size() ? lines.get(i) : "(none)";
			String then = i < pinned.size() ? pinned.get(i) : "(none)";
			if (!now.equals(then)) {
				changed.add("line " + (i + 1) + "\n  pinned: " + then + "\n  now:    " + now);
			}
		}
		assertThat(changed).as("refusals that changed; if meant, run with -Dpenitent.refusals.update=true")
				.isEmpty();
	}

	/** One line per case, {@code path | value | the refusal}, or what happened if none was refused. */
	private List<String> lines() {
		Paths paths = pkg(Paths.class);
		Blocks blocks = pkg(Blocks.class);
		BigDecimal beyond = new BigDecimal("1E+126");
		LocalDate tooLate = LocalDate.of(10000, 1, 1);
		LocalDate tooEarly = LocalDate.of(-4714, 12, 31);
		Duration hundredDays = Duration.ofDays(100);
		Map<String, Runnable> cases = new LinkedHashMap<>();

		cases.put("parameter NUMBER | BigDecimal 1E+126", () -> paths.number(beyond));
		cases.put("parameter NUMBER | Double NaN", () -> paths.number(Double.NaN));
		cases.put("parameter NUMBER | Double 1E+300", () -> paths.number(1e300d));
		cases.put("parameter NUMBER | String 1,5", () -> paths.number("1,5"));
		cases.put("parameter NUMBER | StringBuilder 12", () -> paths.number(new StringBuilder("12")));
		cases.put("parameter PLS_INTEGER | BigDecimal 1.5", () -> paths.integer(new BigDecimal("1.5")));
		cases.put("parameter VARCHAR2 | Double 1.5", () -> paths.text(1.5d));
		cases.put("parameter VARCHAR2 | Double NaN", () -> paths.text(Double.NaN));
		cases.put("parameter VARCHAR2 | String of 32768", () -> paths.text("a".repeat(32768)));
		cases.put("parameter BINARY_FLOAT | Long 16777217", () -> paths.binaryFloat(16777217L));
		cases.put("parameter DATE | LocalDate 10000-01-01", () -> paths.date(tooLate));
		cases.put("parameter DATE | LocalDate -4714-12-31", () -> paths.date(tooEarly));
		cases.put("parameter TIMESTAMP WITH TIME ZONE | ZonedDateTime 10000", () -> paths
				.timestampTz(ZonedDateTime.of(10000, 1, 1, 0, 0, 0, 0, ZoneId.of("America/Sao_Paulo"))));
		cases.put("parameter INTERVAL DAY TO SECOND | Duration 100 days", () -> paths.interval(hundredDays));
		cases.put("parameter INTERVAL DAY TO SECOND | Duration 1 ns", () -> paths.interval(Duration.ofNanos(1)));
		cases.put("parameter INTERVAL DAY TO SECOND | String abc", () -> paths.interval("abc"));
		cases.put("parameter RAW | byte[32768]", () -> paths.raw(new byte[32768]));
		cases.put("parameter NVARCHAR2 | String of 16384", () -> paths.nationalText("a".repeat(16384)));
		cases.put("parameter NVARCHAR2 | String of 16383", () -> paths.nationalText("a".repeat(16383)));
		cases.put("parameter VARCHAR2 | Double Infinity", () -> paths.text(Double.POSITIVE_INFINITY));

		cases.put("IN OUT NUMBER | BigDecimal 1E+126", () -> paths.inOutNumber(PlsqlOut.of(beyond)));
		cases.put("IN OUT NUMBER | Double NaN", () -> paths.inOutNumberOfDouble(PlsqlOut.of(Double.NaN)));
		cases.put("IN OUT VARCHAR2 | Double 1.5", () -> paths.inOutText(PlsqlOut.of(1.5d)));
		cases.put("IN OUT VARCHAR2 | String of 32768", () -> paths.inOutLongText(PlsqlOut.of("a".repeat(32768))));

		cases.put("element NUMBER | BigDecimal 1E+126", () -> paths.numbers(List.of(BigDecimal.ONE, beyond)));
		cases.put("element NUMBER | Double NaN", () -> paths.numbersOfDouble(List.of(Double.NaN)));
		cases.put("element NUMBER | Double 1E+300", () -> paths.numbersOfDouble(List.of(1e300d)));
		cases.put("element NUMBER | String 1,5", () -> paths.numbersOfText(List.of("1,5")));
		cases.put("element INTEGER | BigDecimal 1.5", () -> paths.integers(List.of(new BigDecimal("1.5"))));
		cases.put("element VARCHAR2(5) | String abcdef", () -> paths.texts(List.of("ab", "abcdef")));
		cases.put("element VARCHAR2(5) | Double 1.5", () -> paths.textsOfDouble(List.of(1.5d)));
		cases.put("element BINARY_FLOAT | Long 16777217", () -> paths.binaryFloats(List.of(16777217L)));
		cases.put("element DATE | LocalDate 10000-01-01", () -> paths.dates(List.of(tooLate)));
		cases.put("element RAW(4) | byte[5]", () -> paths.raws(List.of(new byte[5])));
		cases.put("element INTERVAL DAY(2) TO SECOND(3) | Duration 100 days",
				() -> paths.intervals(List.of(hundredDays)));
		cases.put("element INTERVAL DAY(2) TO SECOND(3) | Duration 1 ns",
				() -> paths.intervals(List.of(Duration.ofNanos(1))));

		Obj empty = Obj.empty();
		cases.put("attribute VARCHAR2(5) | String abcdef", () -> paths.object(new Obj("abcdef", null, null, null,
				null, null, null, null)));
		cases.put("attribute RAW(4) | byte[5]", () -> paths.object(new Obj(null, new byte[5], null, null, null, null,
				null, null)));
		cases.put("attribute NUMBER | BigDecimal 1E+126", () -> paths.object(new Obj(null, null, beyond, null, null,
				null, null, null)));
		cases.put("attribute INTEGER | BigDecimal 1.5", () -> paths.object(new Obj(null, null, null,
				new BigDecimal("1.5"), null, null, null, null)));
		cases.put("attribute BINARY_FLOAT | Long 16777217", () -> paths.object(new Obj(null, null, null, null,
				16777217L, null, null, null)));
		cases.put("attribute DATE | LocalDate 10000-01-01", () -> paths.object(new Obj(null, null, null, null, null,
				tooLate, null, null)));
		cases.put("attribute INTERVAL DAY(2) TO SECOND(3) | Duration 100 days", () -> paths.object(new Obj(null,
				null, null, null, null, null, hundredDays, null)));
		cases.put("attribute VARCHAR2(5) | Double 1.5", () -> paths.objectOfDoubles(ObjOfDoubles.of(1.5d, null,
				null)));
		cases.put("attribute NUMBER | Double NaN", () -> paths.objectOfDoubles(ObjOfDoubles.of(null, Double.NaN,
				null)));
		cases.put("attribute NUMBER | Double 1E+300", () -> paths.objectOfDoubles(ObjOfDoubles.of(null, 1e300d,
				null)));
		cases.put("attribute NUMBER | String 1,5", () -> paths.objectOfTexts(new ObjOfTexts(null, null, "1,5", null, null, null, null, null)));
		cases.put("attribute's element VARCHAR2(5) | String abcdef", () -> paths.object(new Obj(null, null, null,
				null, null, null, null, List.of("ab", "abcdef"))));
		cases.put("attribute's element VARCHAR2(5) | Double 1.5", () -> paths.objectOfDoubles(ObjOfDoubles.of(null,
				null, List.of(1.5d))));
		cases.put("no refusal | an empty object", () -> paths.object(empty));

		cases.put("block | BigDecimal 1E+126", () -> blocks.describe(beyond));
		cases.put("block | LocalDate 10000-01-01", () -> blocks.describe(tooLate));

		List<String> lines = new ArrayList<>();
		cases.forEach((name, call) -> lines.add(name + " | " + outcome(call)));
		return lines;
	}

	private static String outcome(Runnable call) {
		try {
			call.run();
			return "taken";
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replace("\n", "\\n");
		}
	}
}
