package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A RECORD and a {@code %ROWTYPE} where the driver binds no type a package declares, Oracle 11.2 (#452): a routine's
 * goes field by field, through a variable of its type in the call's block, in every direction, a nested RECORD, a
 * {@code BOOLEAN}, a date before Christ, a time zone, a {@code RAW} and a {@code CLOB} field included; a
 * {@code @PlsqlBlock}'s is refused before the call. Field by field, Oracle checks each field as it is assigned: a
 * {@code NATURAL} field refuses {@code -1}, which the driver's {@code Struct} cannot carry at all (#478); and a
 * temporary {@code CLOB} a routine puts in a RECORD is read, where the driver's {@code Struct} loses it (#529).
 *
 * <p>On 11.2 it runs on the database's own connections; on 12c, on connections whose metadata reports 11.2, a pool of
 * their own, which take the same way. From 18c on, which describes a package's types only in {@code ALL_PLSQL_*},
 * not in {@code ALL_ARGUMENTS}, where 11.2's dialect reads them, it is skipped.
 */
class RecordsOn11gTest extends OracleIntegrationTest {

	record Inner(String code, BigDecimal qty) {
	}

	record Rec(Long id, Boolean flag, LocalDateTime born, OffsetDateTime atZone, byte[] bytes, String body, Integer small,
			Inner inner) {
	}

	record Item(Long id, String name, BigDecimal price, LocalDateTime createdAt) {
	}

	@PlsqlPackage("RFO_PKG")
	interface Records {
		@PlsqlRoutine("ECHO") Rec echo(Rec p);

		@PlsqlRoutine("GIVE") void give(String w, PlsqlOut<Rec> p);

		@PlsqlRoutine("BUMP") void bump(PlsqlOut<Rec> p);

		@PlsqlRoutine("SEEN") String seen(Rec p);

		@PlsqlRoutine("TEMP_BODY") Rec tempBody(String v);

		@PlsqlRoutine("ECHO_ROW") Item echoRow(Item p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := rfo_pkg.seen(:p); end;")
		String seen(@PlsqlType("RFO_PKG.REC_T") Rec p);
	}

	private static HikariDataSource pool;

	private static DataSource on11g;

	@BeforeAll
	static void create() throws SQLException {
		if (DATABASE_MAJOR_VERSION == 12) {
			pool = newPool();
			on11g = OtherVersions.reporting(pool, Map.of("getDatabaseMajorVersion", 11,
					"getDatabaseMinorVersion", 2));
		} else {
			on11g = DATA_SOURCE;
		}
		execute("CREATE TABLE rfo_item (id NUMBER(19), name VARCHAR2(30), price NUMBER(10,2), created_at DATE)",
				"CREATE OR REPLACE PACKAGE rfo_pkg AS"
						+ " TYPE inner_t IS RECORD (code VARCHAR2(10), qty NUMBER);"
						+ " TYPE rec_t IS RECORD (id NUMBER, flag BOOLEAN, born DATE, at_zone TIMESTAMP WITH TIME ZONE,"
						+ " bytes RAW(10), body CLOB, small NATURAL, inner inner_t);"
						+ " FUNCTION echo(p rec_t) RETURN rec_t;"
						+ " PROCEDURE give(w VARCHAR2, p OUT rec_t);"
						+ " PROCEDURE bump(p IN OUT rec_t);"
						+ " FUNCTION seen(p rec_t) RETURN VARCHAR2;"
						+ " FUNCTION temp_body(v VARCHAR2) RETURN rec_t;"
						+ " FUNCTION echo_row(p rfo_item%ROWTYPE) RETURN rfo_item%ROWTYPE; END;",
				"CREATE OR REPLACE PACKAGE BODY rfo_pkg AS"
						+ " FUNCTION echo(p rec_t) RETURN rec_t IS BEGIN RETURN p; END;"
						+ " PROCEDURE give(w VARCHAR2, p OUT rec_t) IS BEGIN p.id := 7; p.flag := w = 'yes';"
						+ " p.inner.code := w; END;"
						+ " PROCEDURE bump(p IN OUT rec_t) IS BEGIN p.id := p.id + 1; p.flag := NOT p.flag;"
						+ " p.inner.qty := p.inner.qty * 2; END;"
						+ " FUNCTION seen(p rec_t) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(p.id), '-') || '/'"
						+ " || CASE WHEN p.flag THEN 't' WHEN NOT p.flag THEN 'f' ELSE '-' END || '/'"
						+ " || NVL(p.inner.code, '-'); END;"
						+ " FUNCTION temp_body(v VARCHAR2) RETURN rec_t IS r rec_t; BEGIN"
						+ " DBMS_LOB.CREATETEMPORARY(r.body, TRUE); DBMS_LOB.WRITEAPPEND(r.body, LENGTH(v), v);"
						+ " RETURN r; END;"
						+ " FUNCTION echo_row(p rfo_item%ROWTYPE) RETURN rfo_item%ROWTYPE IS BEGIN RETURN p; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE rfo_pkg", "DROP TABLE rfo_item PURGE");
		if (pool != null) {
			pool.close();
		}
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@BeforeEach
	void notAfter12c() {
		assumeTrue(DATABASE_MAJOR_VERSION <= 12, "18c and later describe a package's types only in ALL_PLSQL_*");
	}

	private Records records() {
		return PlsqlPackages.create(Records.class, on11g);
	}

	private static final LocalDateTime BEFORE_CHRIST = LocalDateTime.of(-43, 3, 15, 10, 0, 0);

	private static Rec full(Boolean flag) {
		return new Rec(1L, flag, BEFORE_CHRIST, OffsetDateTime.of(2025, 3, 9, 2, 30, 15, 0, ZoneOffset.ofHours(-3)),
				new byte[] { 1, 2, (byte) 0xFF }, "body", 5, new Inner("c", new BigDecimal("2.5")));
	}

	private static void assertSame(Rec actual, Rec expected) {
		assertThat(actual).usingRecursiveComparison().ignoringFields("bytes").isEqualTo(expected);
		assertThat(actual.bytes()).isEqualTo(expected.bytes());
	}

	@Test
	@DisplayName("IN and the return value: every field, a nested RECORD's, a BOOLEAN TRUE, FALSE and NULL, a date before"
			+ " Christ, a time zone, a RAW and a CLOB")
	void in_and_returned() {
		for (Boolean flag : Arrays.asList(true, false, null)) {
			Rec sent = full(flag);
			assertSame(records().echo(sent), sent);
		}
	}

	@Test
	@DisplayName("an OUT and an IN OUT, field by field, the nested RECORD's fields too")
	void out_and_in_out() {
		PlsqlOut<Rec> out = new PlsqlOut<>();
		records().give("yes", out);
		assertThat(out.get().id()).isEqualTo(7L);
		assertThat(out.get().flag()).isTrue();
		assertThat(out.get().inner().code()).isEqualTo("yes");
		assertThat(out.get().body()).isNull();

		PlsqlOut<Rec> inOut = PlsqlOut.of(full(true));
		records().bump(inOut);
		assertThat(inOut.get().id()).isEqualTo(2L);
		assertThat(inOut.get().flag()).isFalse();
		assertThat(inOut.get().inner().qty()).isEqualByComparingTo("5");
		assertThat(inOut.get().born()).isEqualTo(BEFORE_CHRIST);
	}

	@Test
	@DisplayName("a null record goes as PL/SQL's NULL record, its fields NULL, the nested one's too")
	void null_record() {
		assertThat(records().seen(null)).isEqualTo("-/-/-");
		assertThat(records().seen(new Rec(3L, null, null, null, null, null, null, null))).isEqualTo("3/-/-");
	}

	@Test
	@DisplayName("a %ROWTYPE of a table, both ways")
	void rowtype() {
		Item item = new Item(1L, "one", new BigDecimal("9.99"), LocalDateTime.of(2026, 12, 30, 13, 45, 7));
		assertThat(records().echoRow(item)).isEqualTo(item);
	}

	@Test
	@DisplayName("a NATURAL field refuses -1 as Oracle assigns it, before the routine runs")
	void range_checked_by_oracle() {
		Rec negative = new Rec(1L, true, null, null, null, null, -1, null);
		assertThatThrownBy(() -> records().echo(negative)).hasMessageContaining("ORA-06502");
	}

	@Test
	@DisplayName("a temporary CLOB the routine puts in the RECORD is read")
	void temporary_lob() {
		assertThat(records().tempBody("hello").body()).isEqualTo("hello");
	}

	@Test
	@DisplayName("the call goes through a block, which fills a variable of the type field by field")
	void the_block_sent() {
		String sql = String.join("\n", debugLines(() -> records().seen(full(true))));

		assertThat(sql).contains("penitent_1 PENITENT_IT_CORE.RFO_PKG.REC_T;", "penitent_1.\"ID\" := ?;",
				"penitent_1.\"FLAG\" := (? = 1);", "penitent_1.\"INNER\".\"CODE\" := ?;", "P => penitent_1");
	}

	@Test
	@DisplayName("a block's RECORD is refused before the call, naming the way around it")
	void block_refused() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, on11g);
		assertThatThrownBy(() -> blocks.seen(full(true))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter p is a PENITENT_IT_CORE.RFO_PKG.REC_T, a type a package or a table"
						+ " declares, which Oracle binds from 12c on, and this database is Oracle 11")
				.hasMessageContaining("send its fields as parameters of their own");
	}

	/** The call log's lines at DEBUG while {@code call} runs, which show the SQL sent. */
	private static List<String> debugLines(Runnable call) {
		ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
				.getLogger("io.github.rponte.penitent.call");
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> events =
				new ch.qos.logback.core.read.ListAppender<>();
		ch.qos.logback.classic.Level level = logger.getLevel();
		events.start();
		logger.addAppender(events);
		logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
		try {
			call.run();
		} finally {
			logger.detachAppender(events);
			logger.setLevel(level);
		}
		return events.list.stream().map(e -> e.getFormattedMessage()).toList();
	}
}
