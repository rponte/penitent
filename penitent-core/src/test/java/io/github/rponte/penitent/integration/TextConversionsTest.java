package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A value sent as another kind than its target's, a text to a number, a number to a text, a date to a text, a text to
 * a date (#199): converted in Java, the same whatever the session, where one conversion exists; refused before the
 * call, saying how to state the format, where only the developer knows it. Oracle converted them by the session's
 * NLS settings, which the driver takes from the JVM's locale and zone, so the same call answered differently by
 * where the JVM ran, or rounded a decimal into an integer silently.
 *
 * <p>Every case runs on two sessions: AMERICA, numbers {@code .,}, and a Brazilian one in Tokyo, numbers {@code ,.},
 * dates {@code DD/MM/RR}. The results are the same on both.
 */
class TextConversionsTest extends OracleIntegrationTest {

	@PlsqlPackage("TXC_PKG")
	interface TextToNumber {
		String num(String pValue);

		String flt(String pValue);

		String bdbl(String pValue);

		String pint(String pValue);

		String intg(String pValue);

		@PlsqlRoutine("PINT")
		String pintDecimal(BigDecimal pValue);

		@PlsqlRoutine("PINT")
		String pintDouble(Double pValue);

		@PlsqlRoutine("INTG")
		String intgDecimal(BigDecimal pValue);

		void inOut(PlsqlOut<String> pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface NumberToText {
		String txt(Long pValue);

		@PlsqlRoutine("TXT")
		String txtDecimal(BigDecimal pValue);

		@PlsqlRoutine("TXT")
		String txtDouble(Double pValue);

		@PlsqlRoutine("TXT")
		String txtInteger(Integer pValue);

		@PlsqlRoutine("CHR")
		String chrDecimal(BigDecimal pValue);

		@PlsqlRoutine("NVC")
		String nvcDecimal(BigDecimal pValue);

		@PlsqlRoutine("CLB")
		String clbDecimal(BigDecimal pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface DateToText {
		@PlsqlRoutine("TXT")
		String txtDate(LocalDate pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface DateTimeToText {
		@PlsqlRoutine("TXT")
		String txtDateTime(LocalDateTime pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface OffsetToText {
		@PlsqlRoutine("TXT")
		String txtOffset(OffsetDateTime pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface UtilDateToText {
		@PlsqlRoutine("TXT")
		String txtUtilDate(java.util.Date pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TimestampToText {
		@PlsqlRoutine("TXT")
		String txtTimestamp(Timestamp pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToDate {
		String dte(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToTimestamp {
		String ts(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToTimestampTz {
		String tstz(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToTimestampLtz {
		String tsltz(String pValue);
	}

	/** TXC_T (n NUMBER, i INTEGER, k NUMBER(5,0), s VARCHAR2(40), d DATE). */
	record Obj(String n, BigDecimal i, BigDecimal k, BigDecimal s, LocalDate d) {
	}

	/** TXC_T with its text attribute given a date, and its date attribute a text. */
	record ObjDateAsText(String n, BigDecimal i, BigDecimal k, LocalDate s, String d) {
	}

	/** TXC_PKG.REC (n NUMBER, i PLS_INTEGER, s VARCHAR2(40)). */
	record Rec(String n, BigDecimal i, BigDecimal s) {
	}

	@PlsqlPackage("TXC_PKG")
	interface Composites {
		String objIn(Obj pValue);

		String recIn(Rec pValue);

		String numsIn(List<String> pValues);

		String txtsIn(List<BigDecimal> pValues);
	}

	/** Dates and times, read into Strings (N2). */
	@PlsqlPackage("TXC_PKG")
	interface DatesAsText {
		String dateOut();

		String tsOut();

		String tstzOut();

		String tstzRegionOut();

		String tsltzOut();

		void dateOutParam(PlsqlOut<String> pValue);

		AsTextObj objOut();
	}

	/** TXC_T read with every attribute as text. */
	record AsTextObj(String n, String i, String k, String s, String d) {
	}

	record DatesRow(String d, String t, String tz, String region, String ltz) {
	}

	interface DateCursors {
		@io.github.rponte.penitent.PlsqlBlock("begin open :result for select txc_pkg.date_out d, txc_pkg.ts_out t,"
				+ " txc_pkg.tstz_out tz, txc_pkg.tstz_region_out region, txc_pkg.tsltz_out ltz from dual; end;")
		List<DatesRow> rows();
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToRaw {
		String rawHex(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToBoolean {
		String bool(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface TextToInterval {
		String ds(String pValue);

		String ym(String pValue);
	}

	@PlsqlPackage("TXC_PKG")
	interface CompositeDates {
		@PlsqlRoutine("OBJ_IN")
		String objIn(ObjDateAsText pValue);
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				try {
					s.execute(sql);
				} catch (SQLException e) {
					if (!sql.startsWith("DROP")) {
						throw new IllegalStateException(sql, e);
					}
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static final String CANONICAL = "NVL(TO_CHAR(%s, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,'''), 'NULL')";

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE txc_t AS OBJECT (n NUMBER, i INTEGER, k NUMBER(5,0), s VARCHAR2(40), d DATE)",
				"CREATE TYPE txc_nums_t AS TABLE OF NUMBER", "CREATE TYPE txc_txts_t AS TABLE OF VARCHAR2(40)",
				"CREATE PACKAGE txc_pkg AS TYPE rec IS RECORD (n NUMBER, i PLS_INTEGER, s VARCHAR2(40));"
						+ " FUNCTION num(p_value NUMBER) RETURN VARCHAR2; FUNCTION flt(p_value FLOAT) RETURN VARCHAR2;"
						+ " FUNCTION bdbl(p_value BINARY_DOUBLE) RETURN VARCHAR2;"
						+ " FUNCTION pint(p_value PLS_INTEGER) RETURN VARCHAR2; FUNCTION intg(p_value INTEGER) RETURN VARCHAR2;"
						+ " PROCEDURE in_out(p_value IN OUT NUMBER);"
						+ " FUNCTION txt(p_value VARCHAR2) RETURN VARCHAR2; FUNCTION chr(p_value CHAR) RETURN VARCHAR2;"
						+ " FUNCTION nvc(p_value NVARCHAR2) RETURN VARCHAR2; FUNCTION clb(p_value CLOB) RETURN VARCHAR2;"
						+ " FUNCTION dte(p_value DATE) RETURN VARCHAR2; FUNCTION ts(p_value TIMESTAMP) RETURN VARCHAR2;"
						+ " FUNCTION tstz(p_value TIMESTAMP WITH TIME ZONE) RETURN VARCHAR2;"
						+ " FUNCTION tsltz(p_value TIMESTAMP WITH LOCAL TIME ZONE) RETURN VARCHAR2;"
						+ " FUNCTION obj_in(p_value txc_t) RETURN VARCHAR2; FUNCTION rec_in(p_value rec) RETURN VARCHAR2;"
						+ " FUNCTION nums_in(p_values txc_nums_t) RETURN VARCHAR2;"
						+ " FUNCTION txts_in(p_values txc_txts_t) RETURN VARCHAR2;"
						+ " FUNCTION date_out RETURN DATE; FUNCTION ts_out RETURN TIMESTAMP;"
						+ " FUNCTION tstz_out RETURN TIMESTAMP WITH TIME ZONE;"
						+ " FUNCTION tstz_region_out RETURN TIMESTAMP WITH TIME ZONE;"
						+ " FUNCTION tsltz_out RETURN TIMESTAMP WITH LOCAL TIME ZONE;"
						+ " PROCEDURE date_out_param(p_value OUT DATE); FUNCTION obj_out RETURN txc_t;"
						+ " FUNCTION raw_hex(p_value RAW) RETURN VARCHAR2; FUNCTION bool(p_value BOOLEAN) RETURN VARCHAR2;"
						+ " FUNCTION ds(p_value INTERVAL DAY TO SECOND) RETURN VARCHAR2;"
						+ " FUNCTION ym(p_value INTERVAL YEAR TO MONTH) RETURN VARCHAR2; END;",
				"CREATE PACKAGE BODY txc_pkg AS"
						+ " FUNCTION num(p_value NUMBER) RETURN VARCHAR2 IS BEGIN RETURN " + c("p_value") + "; END;"
						+ " FUNCTION flt(p_value FLOAT) RETURN VARCHAR2 IS BEGIN RETURN " + c("p_value") + "; END;"
						+ " FUNCTION bdbl(p_value BINARY_DOUBLE) RETURN VARCHAR2 IS BEGIN RETURN " + c("p_value") + "; END;"
						+ " FUNCTION pint(p_value PLS_INTEGER) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(p_value), 'NULL'); END;"
						+ " FUNCTION intg(p_value INTEGER) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(p_value), 'NULL'); END;"
						+ " PROCEDURE in_out(p_value IN OUT NUMBER) IS BEGIN p_value := p_value * 2; END;"
						+ " FUNCTION txt(p_value VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN '[' || p_value || ']'; END;"
						+ " FUNCTION chr(p_value CHAR) RETURN VARCHAR2 IS BEGIN RETURN '[' || RTRIM(p_value) || ']'; END;"
						+ " FUNCTION nvc(p_value NVARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN '[' || p_value || ']'; END;"
						+ " FUNCTION clb(p_value CLOB) RETURN VARCHAR2 IS BEGIN RETURN '[' || p_value || ']'; END;"
						+ " FUNCTION dte(p_value DATE) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(TO_CHAR(p_value, 'YYYY-MM-DD HH24:MI:SS'), 'NULL'); END;"
						+ " FUNCTION ts(p_value TIMESTAMP) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(TO_CHAR(p_value, 'YYYY-MM-DD HH24:MI:SS'), 'NULL'); END;"
						+ " FUNCTION tstz(p_value TIMESTAMP WITH TIME ZONE) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(TO_CHAR(p_value, 'YYYY-MM-DD HH24:MI:SS TZR'), 'NULL'); END;"
						+ " FUNCTION tsltz(p_value TIMESTAMP WITH LOCAL TIME ZONE) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(TO_CHAR(p_value, 'YYYY-MM-DD HH24:MI:SS'), 'NULL'); END;"
						+ " FUNCTION obj_in(p_value txc_t) RETURN VARCHAR2 IS BEGIN RETURN " + c("p_value.n") + " || ' '"
						+ " || NVL(TO_CHAR(p_value.i), 'NULL') || ' ' || NVL(TO_CHAR(p_value.k), 'NULL') || ' ['"
						+ " || p_value.s || '] ' || NVL(TO_CHAR(p_value.d, 'YYYY-MM-DD'), 'NULL'); END;"
						+ " FUNCTION rec_in(p_value rec) RETURN VARCHAR2 IS BEGIN RETURN " + c("p_value.n") + " || ' '"
						+ " || NVL(TO_CHAR(p_value.i), 'NULL') || ' [' || p_value.s || ']'; END;"
						+ " FUNCTION nums_in(p_values txc_nums_t) RETURN VARCHAR2 IS r VARCHAR2(400);"
						+ " BEGIN FOR i IN 1 .. p_values.COUNT LOOP r := r || " + c("p_values(i)") + " || ';'; END LOOP;"
						+ " RETURN r; END;"
						+ " FUNCTION txts_in(p_values txc_txts_t) RETURN VARCHAR2 IS r VARCHAR2(400);"
						+ " BEGIN FOR i IN 1 .. p_values.COUNT LOOP r := r || '[' || p_values(i) || ']'; END LOOP;"
						+ " RETURN r; END;"
						+ " FUNCTION date_out RETURN DATE IS BEGIN RETURN TO_DATE('2026-11-28 13:45:00', 'YYYY-MM-DD HH24:MI:SS'); END;"
						+ " FUNCTION ts_out RETURN TIMESTAMP IS BEGIN"
						+ " RETURN TO_TIMESTAMP('2026-11-28 13:45:00.123', 'YYYY-MM-DD HH24:MI:SS.FF3'); END;"
						+ " FUNCTION tstz_out RETURN TIMESTAMP WITH TIME ZONE IS BEGIN"
						+ " RETURN TO_TIMESTAMP_TZ('2026-11-28 13:45:00 -03:00', 'YYYY-MM-DD HH24:MI:SS TZH:TZM'); END;"
						// in June, out of the daylight saving time Brazil kept until 2019, which an older time zone
						// file still has, as 12.2's
						+ " FUNCTION tstz_region_out RETURN TIMESTAMP WITH TIME ZONE IS BEGIN"
						+ " RETURN TO_TIMESTAMP_TZ('2026-06-15 13:45:00 America/Sao_Paulo', 'YYYY-MM-DD HH24:MI:SS TZR'); END;"
						+ " FUNCTION tsltz_out RETURN TIMESTAMP WITH LOCAL TIME ZONE IS BEGIN"
						+ " RETURN TO_TIMESTAMP_TZ('2026-11-28 16:45:00 +00:00', 'YYYY-MM-DD HH24:MI:SS TZH:TZM'); END;"
						+ " PROCEDURE date_out_param(p_value OUT DATE) IS BEGIN p_value := date_out; END;"
						+ " FUNCTION obj_out RETURN txc_t IS BEGIN RETURN txc_t(1.5, 7, 8, '1,5', date_out); END;"
						+ " FUNCTION raw_hex(p_value RAW) RETURN VARCHAR2 IS BEGIN RETURN NVL(RAWTOHEX(p_value), 'NULL'); END;"
						+ " FUNCTION bool(p_value BOOLEAN) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN CASE WHEN p_value THEN 'TRUE' WHEN NOT p_value THEN 'FALSE' ELSE 'NULL' END; END;"
						+ " FUNCTION ds(p_value INTERVAL DAY TO SECOND) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN EXTRACT(DAY FROM p_value) || 'd ' || EXTRACT(HOUR FROM p_value) || 'h '"
						+ " || EXTRACT(MINUTE FROM p_value) || 'm ' || " + c("EXTRACT(SECOND FROM p_value)") + " || 's'; END;"
						+ " FUNCTION ym(p_value INTERVAL YEAR TO MONTH) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN EXTRACT(YEAR FROM p_value) || 'y ' || EXTRACT(MONTH FROM p_value) || 'm'; END; END;");
	}

	private static String c(String expression) {
		return String.format(CANONICAL, expression);
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE txc_pkg", "DROP TYPE txc_txts_t FORCE", "DROP TYPE txc_nums_t FORCE", "DROP TYPE txc_t FORCE");
	}

	private static HikariDataSource pool(String initSql) {
		HikariConfig config = new HikariConfig();
		try (HikariDataSource template = newPool()) {
			config.setJdbcUrl(template.getJdbcUrl());
			config.setUsername(template.getUsername());
			config.setPassword(template.getPassword());
		}
		config.setMaximumPoolSize(2);
		if (initSql != null) {
			config.setConnectionInitSql(initSql);
		}
		return new HikariDataSource(config);
	}

	/** {@code check} on an AMERICA session and on a Brazilian one in Tokyo: the same result, whatever the session. */
	private static void onEverySession(Consumer<DataSource> check) {
		try (HikariDataSource america = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' NLS_LANGUAGE = 'AMERICAN'");
				HikariDataSource brazil = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL'"
						+ " NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE' TIME_ZONE = 'Asia/Tokyo'")) {
			check.accept(america);
			check.accept(brazil);
		}
	}

	private static <T> T proxy(Class<T> type, DataSource ds) {
		return PlsqlPackages.create(type, ds);
	}

	// --- a text to a number -------------------------------------------------------------------------------------

	@Test
	@DisplayName("a numeric text to a NUMBER, a FLOAT, a BINARY_DOUBLE: read in Java, the same on every session")
	void numeric_text_to_a_number() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			assertThat(p.num("1.5")).isEqualTo("1.5");
			assertThat(p.num("-0.25")).isEqualTo("-.25");
			assertThat(p.num(".5")).isEqualTo(".5");
			assertThat(p.num("42")).isEqualTo("42");
			assertThat(p.num(" 42 ")).isEqualTo("42");
			assertThat(p.num("+7")).isEqualTo("7");
			assertThat(p.num("007")).isEqualTo("7");
			assertThat(p.num("1e3")).isEqualTo("1000");
			assertThat(p.num("1.5E-2")).isEqualTo(".015");
			assertThat(p.flt("1.5")).isEqualTo("1.5");
			assertThat(p.bdbl("1.5")).isEqualTo("1.5");
		});
	}

	@Test
	@DisplayName("an empty text to a NUMBER: NULL, as Oracle takes it")
	void empty_text_to_a_number() {
		onEverySession(ds -> assertThat(proxy(TextToNumber.class, ds).num("")).isEqualTo("NULL"));
	}

	@Test
	@DisplayName("a text that is not a number read the same way everywhere: refused before the call, saying how to write it")
	void ambiguous_text_to_a_number() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			for (String text : new String[] { "1,5", "1.234,5", "1,234.5", "1 000", "abc", "R$ 10", "10%" }) {
				assertThatThrownBy(() -> p.num(text)).as(text).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.NUM is a NUMBER")
						.hasMessageContaining("'" + text + "'")
						.hasMessageContaining("a point as the decimal separator")
						.hasMessageContaining("BigDecimal");
			}
		});
	}

	@Test
	@DisplayName("a numeric text is read the same whatever the JVM's own locale")
	void numeric_text_whatever_the_jvm_locale() {
		Locale before = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("pt-BR"));
			onEverySession(ds -> {
				assertThat(proxy(TextToNumber.class, ds).num("1.5")).isEqualTo("1.5");
				assertThatThrownBy(() -> proxy(TextToNumber.class, ds).num("1,5"))
						.isInstanceOf(PlsqlMappingException.class);
			});
		} finally {
			Locale.setDefault(before);
		}
	}

	// --- a decimal to an integer ---------------------------------------------------------------------------------

	@Test
	@DisplayName("an integer to a PLS_INTEGER or an INTEGER, as a text or a number: sent")
	void integer_to_an_integer_type() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			assertThat(p.pint("42")).isEqualTo("42");
			assertThat(p.intg("42")).isEqualTo("42");
			assertThat(p.pintDecimal(new BigDecimal("42"))).isEqualTo("42");
			assertThat(p.pintDecimal(new BigDecimal("42.0"))).isEqualTo("42");
			assertThat(p.pintDouble(42d)).isEqualTo("42");
		});
	}

	@Test
	@DisplayName("a decimal to a PLS_INTEGER or an INTEGER, as a text or a number: refused, not rounded silently")
	void decimal_to_an_integer_type() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			assertThatThrownBy(() -> p.pint("1.5")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.PINT is a PLS_INTEGER, an integer")
					.hasMessageContaining("1.5").hasMessageContaining("round");
			assertThatThrownBy(() -> p.pintDecimal(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("an integer").hasMessageContaining("setScale");
			assertThatThrownBy(() -> p.pintDouble(1.7d)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("an integer");
			assertThatThrownBy(() -> p.intg("2.5")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.INTG is an INTEGER, an integer");
			assertThatThrownBy(() -> p.intgDecimal(new BigDecimal("2.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("an integer");
		});
	}

	// --- a number to a text --------------------------------------------------------------------------------------

	@Test
	@DisplayName("an integer to a VARCHAR2, a CHAR, an NVARCHAR2, a CLOB: written as digits, the same on every session")
	void integer_to_text() {
		onEverySession(ds -> {
			NumberToText p = proxy(NumberToText.class, ds);
			assertThat(p.txt(1234567L)).isEqualTo("[1234567]");
			assertThat(p.txtInteger(-42)).isEqualTo("[-42]");
			assertThat(p.txtDecimal(new BigDecimal("42"))).isEqualTo("[42]");
			assertThat(p.txtDecimal(new BigDecimal("42.00"))).isEqualTo("[42]");
			assertThat(p.txtDecimal(new BigDecimal("1E+25"))).isEqualTo("[10000000000000000000000000]");
			assertThat(p.txtDouble(2d)).isEqualTo("[2]");
			assertThat(p.chrDecimal(new BigDecimal("42"))).isEqualTo("[42]");
			assertThat(p.nvcDecimal(new BigDecimal("42"))).isEqualTo("[42]");
			assertThat(p.clbDecimal(new BigDecimal("42"))).isEqualTo("[42]");
		});
	}

	@Test
	@DisplayName("a decimal to a VARCHAR2, a CHAR, an NVARCHAR2, a CLOB: refused, its separator the routine's to know")
	void decimal_to_text() {
		onEverySession(ds -> {
			NumberToText p = proxy(NumberToText.class, ds);
			assertThatThrownBy(() -> p.txtDecimal(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.TXT is a VARCHAR2")
					.hasMessageContaining("1.5").hasMessageContaining("decimal separator")
					.hasMessageContaining("send a String").hasMessageContaining("@PlsqlConvert");
			assertThatThrownBy(() -> p.txtDouble(1.5d)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is a VARCHAR2");
			assertThatThrownBy(() -> p.txtDecimal(new BigDecimal("0.0000001")))
					.isInstanceOf(PlsqlMappingException.class);
			assertThatThrownBy(() -> p.chrDecimal(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is a CHAR");
			assertThatThrownBy(() -> p.nvcDecimal(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is an NVARCHAR2");
			assertThatThrownBy(() -> p.clbDecimal(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is a CLOB");
		});
	}

	// --- a date to a text, a text to a date ---------------------------------------------------------------------

	@Test
	@DisplayName("a date or a time to a VARCHAR2: refused, on the call and by validate, saying how to state its format")
	void date_to_text() {
		onEverySession(ds -> {
			for (Object[] c : new Object[][] {
					{ DateToText.class, (Runnable) () -> proxy(DateToText.class, ds).txtDate(LocalDate.of(2026, 11, 28)),
							"a LocalDate" },
					{ DateTimeToText.class, (Runnable) () -> proxy(DateTimeToText.class, ds)
							.txtDateTime(LocalDateTime.of(2026, 11, 28, 13, 45)), "a LocalDateTime" },
					{ OffsetToText.class, (Runnable) () -> proxy(OffsetToText.class, ds)
							.txtOffset(OffsetDateTime.parse("2026-11-28T13:45:00-03:00")), "an OffsetDateTime" },
					{ UtilDateToText.class, (Runnable) () -> proxy(UtilDateToText.class, ds)
							.txtUtilDate(new java.util.Date()), "a Date" },
					{ TimestampToText.class, (Runnable) () -> proxy(TimestampToText.class, ds)
							.txtTimestamp(Timestamp.valueOf("2026-11-28 13:45:00")), "a Timestamp" } }) {
				assertThatThrownBy(((Runnable) c[1])::run).as((String) c[2]).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.TXT is a VARCHAR2")
						.hasMessageContaining((String) c[2])
						.hasMessageContaining("DateTimeFormatter").hasMessageContaining("@PlsqlConvert");
				assertThatThrownBy(() -> PlsqlPackages.validate(proxy((Class<?>) c[0], ds))).as((String) c[2])
						.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is a VARCHAR2");
			}
		});
	}

	@Test
	@DisplayName("a text to a DATE, a TIMESTAMP, a TIMESTAMP WITH (LOCAL) TIME ZONE: refused, on the call and by validate")
	void text_to_date() {
		onEverySession(ds -> {
			for (Object[] c : new Object[][] {
					{ TextToDate.class, (Runnable) () -> proxy(TextToDate.class, ds).dte("2026-11-28"), "a DATE" },
					{ TextToTimestamp.class, (Runnable) () -> proxy(TextToTimestamp.class, ds).ts("2026-11-28 13:45:00"),
							"a TIMESTAMP" },
					{ TextToTimestampTz.class, (Runnable) () -> proxy(TextToTimestampTz.class, ds)
							.tstz("2026-11-28 13:45:00 -03:00"), "a TIMESTAMP WITH TIME ZONE" },
					{ TextToTimestampLtz.class, (Runnable) () -> proxy(TextToTimestampLtz.class, ds)
							.tsltz("28/11/2026 13:45:00"), "a TIMESTAMP WITH LOCAL TIME ZONE" } }) {
				assertThatThrownBy(((Runnable) c[1])::run).as((String) c[2]).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("is " + c[2]).hasMessageContaining("a String")
						.hasMessageContaining("java.time").hasMessageContaining("@PlsqlConvert");
				assertThatThrownBy(() -> PlsqlPackages.validate(proxy((Class<?>) c[0], ds))).as((String) c[2])
						.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is " + c[2]);
			}
		});
	}

	// --- IN OUT --------------------------------------------------------------------------------------------------

	@Test
	@DisplayName("an IN OUT String for a NUMBER: sent as a number, read back as its text, on every session")
	void in_out_text_for_a_number() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			PlsqlOut<String> value = PlsqlOut.of("1.5");
			p.inOut(value);
			assertThat(value.get()).isEqualTo("3");
			assertThatThrownBy(() -> p.inOut(PlsqlOut.of("1,5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("'1,5'");
		});
	}

	// --- attributes, fields, elements: the same rules -------------------------------------------------------------

	@Test
	@DisplayName("an OBJECT's attributes: a numeric text read, integers written, a decimal into an integer refused")
	void object_attributes() {
		onEverySession(ds -> {
			Composites p = proxy(Composites.class, ds);
			assertThat(p.objIn(new Obj("1.5", new BigDecimal("7"), new BigDecimal("8"), new BigDecimal("42"), null)))
					.isEqualTo("1.5 7 8 [42] NULL");
			assertThatThrownBy(() -> p.objIn(new Obj("1,5", null, null, null, null)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("N of PENITENT_IT_CORE.TXC_T")
					.hasMessageContaining("'1,5'").hasMessageContaining("a point as the decimal separator");
			assertThatThrownBy(() -> p.objIn(new Obj(null, new BigDecimal("1.5"), null, null, null)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("I of PENITENT_IT_CORE.TXC_T is an INTEGER");
			assertThatThrownBy(() -> p.objIn(new Obj(null, null, new BigDecimal("1.5"), null, null)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("K of PENITENT_IT_CORE.TXC_T is a NUMBER(5,0)");
			assertThatThrownBy(() -> p.objIn(new Obj(null, null, null, new BigDecimal("1.5"), null)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("S of PENITENT_IT_CORE.TXC_T is a VARCHAR2");
		});
	}

	@Test
	@DisplayName("an OBJECT's attributes: a date into a VARCHAR2, a text into a DATE, refused, on the call and by validate")
	void object_attribute_dates() {
		onEverySession(ds -> {
			CompositeDates p = proxy(CompositeDates.class, ds);
			assertThatThrownBy(() -> p.objIn(new ObjDateAsText(null, null, null, LocalDate.of(2026, 11, 28), null)))
					// refused as the binding is made, since it writes and reads the attribute (#199)
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("S of PENITENT_IT_CORE.TXC_T, which ObjDateAsText.s maps, is a VARCHAR2, and a LocalDate"
							+ " would be written into its text and read from it");
			assertThatThrownBy(() -> PlsqlPackages.validate(p)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("of PENITENT_IT_CORE.TXC_T, which ObjDateAsText.");
		});
	}

	@Test
	@DisplayName("a RECORD's fields: the same rules, a PLS_INTEGER field included")
	void record_fields() {
		onEverySession(ds -> {
			Composites p = proxy(Composites.class, ds);
			assertThat(p.recIn(new Rec("1.5", new BigDecimal("7"), new BigDecimal("42")))).isEqualTo("1.5 7 [42]");
			assertThatThrownBy(() -> p.recIn(new Rec("1,5", null, null))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("'1,5'");
			assertThatThrownBy(() -> p.recIn(new Rec(null, new BigDecimal("1.5"), null)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is a PLS_INTEGER, an integer");
			assertThatThrownBy(() -> p.recIn(new Rec(null, null, new BigDecimal("1.5"))))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is a VARCHAR2");
		});
	}

	@Test
	@DisplayName("a collection's elements: the same rules")
	void collection_elements() {
		onEverySession(ds -> {
			Composites p = proxy(Composites.class, ds);
			assertThat(p.numsIn(List.of("1.5", "42"))).isEqualTo("1.5;42;");
			assertThatThrownBy(() -> p.numsIn(List.of("1,5"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("'1,5'");
			assertThat(p.txtsIn(List.of(new BigDecimal("42")))).isEqualTo("[42]");
			assertThatThrownBy(() -> p.txtsIn(List.of(new BigDecimal("1.5")))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("decimal separator");
		});
	}
	// --- N2: a date or a time read into a String: one ISO form, whatever the path and the session ---------------------

	@Test
	@DisplayName("a DATE, a TIMESTAMP, a TIMESTAMP WITH (LOCAL) TIME ZONE read into a String: ISO, the time and the zone kept")
	void dates_read_as_text() {
		onEverySession(ds -> {
			DatesAsText p = proxy(DatesAsText.class, ds);
			assertThat(p.dateOut()).isEqualTo("2026-11-28T13:45:00");
			assertThat(p.tsOut()).isEqualTo("2026-11-28T13:45:00.123");
			assertThat(p.tstzOut()).isEqualTo("2026-11-28T13:45:00-03:00");
			assertThat(p.tstzRegionOut()).isEqualTo("2026-06-15T13:45:00-03:00[America/Sao_Paulo]");
			assertThat(p.tsltzOut()).as("an instant, in UTC, not in the session's zone").isEqualTo("2026-11-28T16:45:00Z");
			PlsqlOut<String> out = new PlsqlOut<>();
			p.dateOutParam(out);
			assertThat(out.get()).isEqualTo("2026-11-28T13:45:00");
			assertThat(p.objOut().d()).isEqualTo("2026-11-28T13:45:00");
			assertThat(proxy(DateCursors.class, ds).rows()).containsExactly(new DatesRow("2026-11-28T13:45:00",
					"2026-11-28T13:45:00.123", "2026-11-28T13:45:00-03:00",
					"2026-06-15T13:45:00-03:00[America/Sao_Paulo]", "2026-11-28T16:45:00Z"));
		});
	}

	@Test
	@DisplayName("a NUMBER and a VARCHAR2 read into Strings: as before, the number's text with a point")
	void numbers_read_as_text() {
		onEverySession(ds -> {
			AsTextObj read = proxy(DatesAsText.class, ds).objOut();
			assertThat(read.n()).isEqualTo("1.5");
			assertThat(read.i()).isEqualTo("7");
			assertThat(read.s()).isEqualTo("1,5");
		});
	}

	// --- N3, N5, N7: refused before the call ------------------------------------------------------------------------

	@Test
	@DisplayName("a String to a RAW: refused, on the call and by validate, not read as hexadecimal")
	void text_to_raw() {
		onEverySession(ds -> {
			assertThatThrownBy(() -> proxy(TextToRaw.class, ds).rawHex("1A")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.RAW_HEX is a RAW")
					.hasMessageContaining("hexadecimal").hasMessageContaining("byte[]");
			assertThatThrownBy(() -> PlsqlPackages.validate(proxy(TextToRaw.class, ds)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is a RAW");
		});
	}

	@Test
	@DisplayName("a String 'NaN' or 'Infinity' to a BINARY_DOUBLE or a NUMBER: refused, a Double holding them instead")
	void not_a_number_as_text() {
		onEverySession(ds -> {
			TextToNumber p = proxy(TextToNumber.class, ds);
			for (String text : new String[] { "NaN", "Infinity", "-Infinity" }) {
				assertThatThrownBy(() -> p.bdbl(text)).as(text).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("'" + text + "'").hasMessageContaining("Double");
				assertThatThrownBy(() -> p.num(text)).as(text).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("'" + text + "'");
			}
		});
	}

	@Test
	@DisplayName("a String to a BOOLEAN: refused before the call, on the call and by validate, saying to send a Boolean")
	void text_to_boolean() {
		onEverySession(ds -> {
			assertThatThrownBy(() -> proxy(TextToBoolean.class, ds).bool("TRUE")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("P_VALUE of PENITENT_IT_CORE.TXC_PKG.BOOL is a")
					.hasMessageContaining("BOOLEAN").hasMessageContaining("Boolean").hasMessageContaining("@PlsqlBoolean");
			assertThatThrownBy(() -> PlsqlPackages.validate(proxy(TextToBoolean.class, ds)))
					.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("BOOLEAN");
		});
	}

	// --- an interval's text, read in Java as Oracle reads it: the whole matrix is in IntervalTextTest ----------

	@Test
	@DisplayName("a String to an INTERVAL: Oracle's literal and ISO 8601, read the same on every session, as before")
	void text_to_interval() {
		onEverySession(ds -> {
			TextToInterval p = proxy(TextToInterval.class, ds);
			assertThat(p.ds("+01 02:03:04.5")).isEqualTo("1d 2h 3m 4.5s");
			assertThat(p.ds("P1DT2H3M4.5S")).isEqualTo("1d 2h 3m 4.5s");
			assertThat(p.ym("01-02")).isEqualTo("1y 2m");
			assertThat(p.ym("P1Y2M")).isEqualTo("1y 2m");
		});
	}
}
