package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Oracle's {@code JSON} type that comes back through an {@code OUT} or an {@code IN OUT}, with every driver (#238):
 * documents of each kind, {@code NULL}, one above 32 KB, an {@code IN OUT} left alone and changed, several at once next
 * to a {@code JSON} return value and {@code IN} and other types, a parameter left to its {@code DEFAULT}, a routine that
 * raises, and a {@code Map}. Drivers 21 and later bind the type itself; driver 19, which does not know it, calls the
 * routine inside an anonymous block, with a {@code JSON} variable that {@code JSON(?)} sets and {@code JSON_SERIALIZE}
 * hands back as a {@code CLOB}. The same results either way.
 */
class JsonOutputsTest extends OracleIntegrationTest {

	private static final int DRIVER_MAJOR_VERSION = new oracle.jdbc.OracleDriver().getMajorVersion();

	private static final String BIG = "{\"text\":\"" + "x".repeat(100_000) + "\"}";

	@PlsqlPackage("JOT_PKG")
	interface Docs {
		@PlsqlRoutine("OUT_P") void out(String kind, PlsqlOut<String> doc);

		@PlsqlRoutine("INOUT_P") void inOut(BigDecimal change, PlsqlOut<String> doc);

		@PlsqlRoutine("MULTI") String multi(String in, BigDecimal n, PlsqlOut<String> out, PlsqlOut<String> inOut,
				PlsqlOut<String> text);

		@PlsqlRoutine("WITH_DEFAULT") void withDefault(PlsqlOut<String> doc);

		@PlsqlRoutine("BOOM") void boom(PlsqlOut<String> doc);

		@PlsqlRoutine("OUT_P") void outAsMap(String kind, PlsqlOut<Map<String, Object>> doc);

		@PlsqlRoutine("INOUT_P") void inOutAsMap(BigDecimal change, PlsqlOut<Map<String, Object>> doc);
	}

	@PlsqlPackage(value = "JOT_PKG", bind = PlsqlBind.BY_NAME)
	interface DocsByName {
		@PlsqlRoutine("INOUT_P") void inOut(PlsqlOut<String> doc, BigDecimal change);
	}

	private Docs docs() {
		return pkg(Docs.class);
	}

	@BeforeAll
	static void create() throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "the JSON type exists only from Oracle 21c on");
		execute("""
				CREATE OR REPLACE PACKAGE jot_pkg AS
					PROCEDURE out_p(kind VARCHAR2, doc OUT JSON);
					PROCEDURE inout_p(change NUMBER, doc IN OUT JSON);
					FUNCTION multi(p_in JSON, n NUMBER, p_out OUT JSON, in_out IN OUT JSON, text OUT VARCHAR2) RETURN JSON;
					PROCEDURE with_default(doc OUT JSON, d NUMBER DEFAULT 5);
					PROCEDURE boom(doc OUT JSON);
				END;""", """
				CREATE OR REPLACE PACKAGE BODY jot_pkg AS
					PROCEDURE out_p(kind VARCHAR2, doc OUT JSON) IS
						l_text CLOB := '{"text":"';
					BEGIN
						CASE kind
							WHEN 'object' THEN doc := JSON('{"a":1,"b":[true,null]}');
							WHEN 'array' THEN doc := JSON('[1,"two",{"three":3}]');
							WHEN 'number' THEN doc := JSON('42');
							WHEN 'string' THEN doc := JSON('"text"');
							WHEN 'big' THEN
								FOR i IN 1 .. 100000 LOOP DBMS_LOB.WRITEAPPEND(l_text, 1, 'x'); END LOOP;
								DBMS_LOB.WRITEAPPEND(l_text, 2, '"}');
								doc := JSON(l_text);
							ELSE doc := NULL;
						END CASE;
					END;
					PROCEDURE inout_p(change NUMBER, doc IN OUT JSON) IS
					BEGIN
						IF change = 1 THEN
							IF doc IS NULL THEN
								doc := JSON('{"was":"null"}');
							ELSE
								doc := JSON('{"wrapped":' || JSON_SERIALIZE(doc RETURNING CLOB) || '}');
							END IF;
						END IF;
					END;
					FUNCTION multi(p_in JSON, n NUMBER, p_out OUT JSON, in_out IN OUT JSON, text OUT VARCHAR2) RETURN JSON IS
					BEGIN
						p_out := JSON('{"out_of":' || NVL(JSON_SERIALIZE(p_in RETURNING CLOB), 'null') || '}');
						in_out := JSON('{"n":' || n || ',"was":' || NVL(JSON_SERIALIZE(in_out RETURNING CLOB), 'null') || '}');
						text := 'n=' || n;
						RETURN JSON('{"returned":' || NVL(JSON_SERIALIZE(p_in RETURNING CLOB), 'null') || '}');
					END;
					PROCEDURE with_default(doc OUT JSON, d NUMBER DEFAULT 5) IS
					BEGIN
						doc := JSON('{"d":' || d || '}');
					END;
					PROCEDURE boom(doc OUT JSON) IS
					BEGIN
						doc := JSON('{"set":true}');
						RAISE_APPLICATION_ERROR(-20001, 'boom');
					END;
				END;""");
	}

	@AfterAll
	static void drop() throws SQLException {
		if (DATABASE_MAJOR_VERSION >= 21) {
			execute("DROP PACKAGE jot_pkg");
		}
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("an OUT: an object, an array, a number and a string at the top, and NULL")
	void out() {
		Map<String, String> expected = new LinkedHashMap<>();
		expected.put("object", "{\"a\":1,\"b\":[true,null]}");
		expected.put("array", "[1,\"two\",{\"three\":3}]");
		expected.put("number", "42");
		expected.put("string", "\"text\"");
		expected.put("null", null);
		for (var kind : expected.entrySet()) {
			PlsqlOut<String> doc = new PlsqlOut<>();
			docs().out(kind.getKey(), doc);
			assertThat(doc.get()).as(kind.getKey()).isEqualTo(kind.getValue());
		}
	}

	@Test
	@DisplayName("an IN OUT the routine leaves: what was sent comes back, as the database writes it, NULL included")
	void in_out_left_alone() {
		Map<String, String> sentAndBack = new LinkedHashMap<>();
		sentAndBack.put("{\"a\": 1, \"b\": [true, null]}", "{\"a\":1,\"b\":[true,null]}");
		sentAndBack.put("[1, \"two\"]", "[1,\"two\"]");
		sentAndBack.put("42", "42");
		sentAndBack.put("\"text\"", "\"text\"");
		sentAndBack.put(null, null);
		for (var sent : sentAndBack.entrySet()) {
			PlsqlOut<String> doc = PlsqlOut.of(sent.getKey());
			docs().inOut(BigDecimal.ZERO, doc);
			assertThat(doc.get()).as(String.valueOf(sent.getKey())).isEqualTo(sent.getValue());
		}
	}

	@Test
	@DisplayName("an IN OUT the routine changes, from a document and from NULL")
	void in_out_changed() {
		PlsqlOut<String> doc = PlsqlOut.of("{\"a\": 1}");
		docs().inOut(BigDecimal.ONE, doc);
		assertThat(doc.get()).isEqualTo("{\"wrapped\":{\"a\":1}}");

		PlsqlOut<String> fromNull = PlsqlOut.of(null);
		docs().inOut(BigDecimal.ONE, fromNull);
		assertThat(fromNull.get()).isEqualTo("{\"was\":\"null\"}");
	}

	@Test
	@DisplayName("a document above 32 KB: an OUT, and an IN OUT both ways")
	void large_document() {
		PlsqlOut<String> out = new PlsqlOut<>();
		docs().out("big", out);
		assertThat(out.get()).isEqualTo(BIG);

		PlsqlOut<String> left = PlsqlOut.of(BIG);
		docs().inOut(BigDecimal.ZERO, left);
		assertThat(left.get()).isEqualTo(BIG);

		PlsqlOut<String> changed = PlsqlOut.of(BIG);
		docs().inOut(BigDecimal.ONE, changed);
		assertThat(changed.get()).isEqualTo("{\"wrapped\":" + BIG + "}");
	}

	@Test
	@DisplayName("a JSON return value, IN, OUT and IN OUT at once, next to a NUMBER in and a VARCHAR2 out, NULL included")
	void several_at_once() {
		for (String sent : Arrays.asList("{\"a\":1}", null)) {
			for (String inOutSent : Arrays.asList("[2]", null)) {
				PlsqlOut<String> out = new PlsqlOut<>();
				PlsqlOut<String> inOut = PlsqlOut.of(inOutSent);
				PlsqlOut<String> text = new PlsqlOut<>();
				String returned = docs().multi(sent, BigDecimal.valueOf(7), out, inOut, text);
				String what = sent + "/" + inOutSent;
				assertThat(returned).as(what).isEqualTo("{\"returned\":" + sent + "}");
				assertThat(out.get()).as(what).isEqualTo("{\"out_of\":" + sent + "}");
				assertThat(inOut.get()).as(what).isEqualTo("{\"n\":7,\"was\":" + inOutSent + "}");
				assertThat(text.get()).as(what).isEqualTo("n=7");
			}
		}
	}

	@Test
	@DisplayName("a parameter left to its DEFAULT")
	void default_left_out() {
		PlsqlOut<String> doc = new PlsqlOut<>();
		docs().withDefault(doc);
		assertThat(doc.get()).isEqualTo("{\"d\":5}");
	}

	@Test
	@DisplayName("a routine that raises: its error, with its code, and the OUT is not set")
	void raises() {
		PlsqlOut<String> doc = new PlsqlOut<>();
		assertThatThrownBy(() -> docs().boom(doc)).isInstanceOf(PlsqlRoutineRaisedException.class)
				.satisfies(e -> assertThat(((PlsqlRoutineRaisedException) e).getCode()).isEqualTo(20001))
				.hasMessageContaining("boom");
		assertThat(doc.get()).isNull();
	}

	@Test
	@DisplayName("as a Map: an OUT, and an IN OUT changed")
	void as_a_map() {
		PlsqlOut<Map<String, Object>> out = new PlsqlOut<>();
		docs().outAsMap("object", out);
		assertThat(out.get()).isEqualTo(Map.of("a", new BigDecimal("1"), "b", Arrays.asList(true, null)));

		PlsqlOut<Map<String, Object>> inOut = PlsqlOut.of(new LinkedHashMap<>(Map.of("a", 1)));
		docs().inOutAsMap(BigDecimal.ONE, inOut);
		assertThat(inOut.get()).isEqualTo(Map.of("wrapped", Map.of("a", new BigDecimal("1"))));
	}

	@Test
	@DisplayName("binding by name")
	void by_name() {
		PlsqlOut<String> doc = PlsqlOut.of("{\"a\":1}");
		pkg(DocsByName.class).inOut(doc, BigDecimal.ONE);
		assertThat(doc.get()).isEqualTo("{\"wrapped\":{\"a\":1}}");
	}

	@Test
	@DisplayName("the call log shows the SQL that was sent: with driver 19, the block, one statement per line")
	void the_log_shows_the_sql_sent() {
		List<String> lines = debugLines(() -> docs().multi("{}", BigDecimal.ONE, new PlsqlOut<>(),
				PlsqlOut.of(null), new PlsqlOut<>()));

		String debug = "DEBUG " + " ".repeat(22);
		List<String> sql = lines.stream().dropWhile(l -> !l.startsWith("DEBUG -> SQL"))
				.takeWhile(l -> !l.startsWith("DEBUG <-")).toList();
		if (DRIVER_MAJOR_VERSION < 21) {
			assertThat(sql).containsExactly(
					"DEBUG -> SQL              : DECLARE",
					debug + "  penitent_3 JSON;",
					debug + "  penitent_4 JSON;",
					debug + "BEGIN",
					debug + "  penitent_4 := JSON(?);",
					debug + "  ? := JSON_SERIALIZE(PENITENT_IT_CORE.JOT_PKG.MULTI(",
					debug + "    P_IN   => JSON(?),",
					debug + "    N      => ?,",
					debug + "    P_OUT  => penitent_3,",
					debug + "    IN_OUT => penitent_4,",
					debug + "    TEXT   => ?",
					debug + "  ) RETURNING CLOB);",
					debug + "  ? := JSON_SERIALIZE(penitent_3 RETURNING CLOB);",
					debug + "  ? := JSON_SERIALIZE(penitent_4 RETURNING CLOB);",
					debug + "END;");
		} else {
			assertThat(sql).containsExactly(
					"DEBUG -> SQL              : {? = call PENITENT_IT_CORE.JOT_PKG.MULTI(",
					debug + "  P_IN   => ?,",
					debug + "  N      => ?,",
					debug + "  P_OUT  => ?,",
					debug + "  IN_OUT => ?,",
					debug + "  TEXT   => ?",
					debug + ")}");
		}
	}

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
		return events.list.stream().map(e -> e.getLevel() + " " + e.getFormattedMessage()).toList();
	}

	@Test
	@DisplayName("validate passes, with driver 19 too")
	void validate() {
		PlsqlPackages.validate(docs());
	}
}
