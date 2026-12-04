package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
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

/**
 * A routine that takes both Oracle's {@code JSON} type and PL/SQL {@code BOOLEAN}, as a return value, {@code IN},
 * {@code OUT} and {@code IN OUT}, with {@code NULL} in each (#315). Two carriers call a routine inside an anonymous
 * block, JSON's with a driver before 21 (#238) and BOOLEAN's with driver 23 or later before Oracle 23ai (#138), and
 * never both: with driver 19 the JSON builds the block and each BOOLEAN is a bind of the call inside it; with driver 23
 * before 23ai, the other way around; elsewhere, the direct call. The same results every way.
 */
class JsonAndBooleanTest extends OracleIntegrationTest {

	private static final String BIG = "{\"text\":\"" + "x".repeat(100_000) + "\"}";

	@PlsqlPackage("JBT_PKG")
	interface Mixed {
		@PlsqlRoutine("F") String f(String jIn, Boolean bIn, PlsqlOut<String> jOut, PlsqlOut<Boolean> bOut,
				PlsqlOut<String> jIo, PlsqlOut<Boolean> bIo);

		@PlsqlRoutine("G") Boolean g(String mode, PlsqlOut<String> jIo, PlsqlOut<Boolean> bOut);

		@PlsqlRoutine("P") void p(Boolean bIn, PlsqlOut<String> jOut, PlsqlOut<Boolean> bOut);

		@PlsqlRoutine("G") Boolean gAsMap(String mode, PlsqlOut<Map<String, Object>> jIo, PlsqlOut<Boolean> bOut);
	}

	@PlsqlPackage(value = "JBT_PKG", bind = PlsqlBind.BY_NAME)
	interface MixedByName {
		@PlsqlRoutine("G") Boolean g(PlsqlOut<Boolean> bOut, PlsqlOut<String> jIo, String pMode);
	}

	private Mixed mixed() {
		return pkg(Mixed.class);
	}

	@BeforeAll
	static void create() throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "the JSON type exists only from Oracle 21c on");
		execute("""
				CREATE OR REPLACE PACKAGE jbt_pkg AS
					FUNCTION f(j_in JSON, b_in BOOLEAN, j_out OUT JSON, b_out OUT BOOLEAN, j_io IN OUT JSON,
						b_io IN OUT BOOLEAN) RETURN JSON;
					FUNCTION g(p_mode VARCHAR2, j_io IN OUT JSON, b_out OUT BOOLEAN) RETURN BOOLEAN;
					PROCEDURE p(b_in BOOLEAN, j_out OUT JSON, b_out OUT BOOLEAN);
				END;""", """
				CREATE OR REPLACE PACKAGE BODY jbt_pkg AS
					FUNCTION b_text(b BOOLEAN) RETURN VARCHAR2 IS
					BEGIN
						RETURN CASE WHEN b THEN 'true' WHEN NOT b THEN 'false' ELSE 'null' END;
					END;
					FUNCTION j_text(j JSON) RETURN CLOB IS
					BEGIN
						RETURN NVL(JSON_SERIALIZE(j RETURNING CLOB), 'null');
					END;
					FUNCTION f(j_in JSON, b_in BOOLEAN, j_out OUT JSON, b_out OUT BOOLEAN, j_io IN OUT JSON,
						b_io IN OUT BOOLEAN) RETURN JSON IS
					BEGIN
						j_out := JSON('{"b_in":' || b_text(b_in) || ',"b_io":' || b_text(b_io) || '}');
						b_out := NOT b_in;
						b_io := NOT b_io;
						j_io := JSON('{"was":' || j_text(j_io) || '}');
						RETURN JSON('{"j_in":' || j_text(j_in) || '}');
					END;
					FUNCTION g(p_mode VARCHAR2, j_io IN OUT JSON, b_out OUT BOOLEAN) RETURN BOOLEAN IS
					BEGIN
						b_out := CASE p_mode WHEN 't' THEN TRUE WHEN 'f' THEN FALSE END;
						IF p_mode <> 'keep' THEN
							j_io := JSON('{"mode":"' || p_mode || '","was":' || j_text(j_io) || '}');
						END IF;
						RETURN CASE p_mode WHEN 't' THEN FALSE WHEN 'f' THEN TRUE END;
					END;
					PROCEDURE p(b_in BOOLEAN, j_out OUT JSON, b_out OUT BOOLEAN) IS
					BEGIN
						j_out := CASE WHEN b_in IS NULL THEN NULL ELSE JSON('{"b_in":' || b_text(b_in) || '}') END;
						b_out := b_in;
					END;
				END;""");
	}

	@AfterAll
	static void drop() throws SQLException {
		if (DATABASE_MAJOR_VERSION >= 21) {
			execute("DROP PACKAGE jbt_pkg");
		}
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private static String text(Boolean b) {
		return b == null ? "null" : b.toString();
	}

	private static Boolean not(Boolean b) {
		return b == null ? null : !b;
	}

	@Test
	@DisplayName("a JSON return value, and JSON and BOOLEAN IN, OUT and IN OUT at once: TRUE, FALSE and NULL in each")
	void every_direction_at_once() {
		List<Boolean> booleans = Arrays.asList(true, false, null);
		List<String> documents = Arrays.asList("{\"a\":1}", null);
		for (String jIn : documents) {
			for (Boolean bIn : booleans) {
				for (String jIoSent : documents) {
					for (Boolean bIoSent : booleans) {
						PlsqlOut<String> jOut = new PlsqlOut<>();
						PlsqlOut<Boolean> bOut = new PlsqlOut<>();
						PlsqlOut<String> jIo = PlsqlOut.of(jIoSent);
						PlsqlOut<Boolean> bIo = PlsqlOut.of(bIoSent);

						String returned = mixed().f(jIn, bIn, jOut, bOut, jIo, bIo);

						String what = jIn + "/" + bIn + "/" + jIoSent + "/" + bIoSent;
						assertThat(returned).as(what).isEqualTo("{\"j_in\":" + jIn + "}");
						assertThat(jOut.get()).as(what)
								.isEqualTo("{\"b_in\":" + text(bIn) + ",\"b_io\":" + text(bIoSent) + "}");
						assertThat(bOut.get()).as(what).isEqualTo(not(bIn));
						assertThat(jIo.get()).as(what).isEqualTo("{\"was\":" + jIoSent + "}");
						assertThat(bIo.get()).as(what).isEqualTo(not(bIoSent));
					}
				}
			}
		}
	}

	@Test
	@DisplayName("a BOOLEAN return value and OUT next to a JSON IN OUT: TRUE, FALSE and NULL, the JSON changed and left")
	void boolean_returned() {
		for (String mode : Arrays.asList("t", "f", "n")) {
			for (String sent : Arrays.asList("[1]", null)) {
				PlsqlOut<String> jIo = PlsqlOut.of(sent);
				PlsqlOut<Boolean> bOut = new PlsqlOut<>();

				Boolean returned = mixed().g(mode, jIo, bOut);

				String what = mode + "/" + sent;
				Boolean expected = switch (mode) {
					case "t" -> true;
					case "f" -> false;
					default -> null;
				};
				assertThat(returned).as(what).isEqualTo(not(expected));
				assertThat(bOut.get()).as(what).isEqualTo(expected);
				assertThat(jIo.get()).as(what).isEqualTo("{\"mode\":\"" + mode + "\",\"was\":" + sent + "}");
			}
		}

		PlsqlOut<String> left = PlsqlOut.of("{\"a\": 1}");
		PlsqlOut<Boolean> bOut = PlsqlOut.of(true);
		assertThat(mixed().g("keep", left, bOut)).isNull();
		assertThat(left.get()).isEqualTo("{\"a\":1}");
		assertThat(bOut.get()).isNull();
	}

	@Test
	@DisplayName("a procedure: a BOOLEAN IN, a JSON OUT and a BOOLEAN OUT, NULL included")
	void procedure() {
		for (Boolean bIn : Arrays.asList(true, false, null)) {
			PlsqlOut<String> jOut = PlsqlOut.of("{\"stale\":true}");
			PlsqlOut<Boolean> bOut = PlsqlOut.of(true);

			mixed().p(bIn, jOut, bOut);

			assertThat(jOut.get()).as(String.valueOf(bIn)).isEqualTo(bIn == null ? null : "{\"b_in\":" + bIn + "}");
			assertThat(bOut.get()).as(String.valueOf(bIn)).isEqualTo(bIn);
		}
	}

	@Test
	@DisplayName("a JSON IN OUT above 32 KB next to a BOOLEAN return value and OUT")
	void large_document() {
		PlsqlOut<String> jIo = PlsqlOut.of(BIG);
		PlsqlOut<Boolean> bOut = new PlsqlOut<>();

		assertThat(mixed().g("t", jIo, bOut)).isFalse();

		assertThat(bOut.get()).isTrue();
		assertThat(jIo.get()).isEqualTo("{\"mode\":\"t\",\"was\":" + BIG + "}");
	}

	@Test
	@DisplayName("the JSON as a Map, next to BOOLEANs")
	void as_a_map() {
		PlsqlOut<Map<String, Object>> jIo = PlsqlOut.of(Map.of("a", 1));
		PlsqlOut<Boolean> bOut = new PlsqlOut<>();

		assertThat(mixed().gAsMap("f", jIo, bOut)).isTrue();

		assertThat(bOut.get()).isFalse();
		assertThat(jIo.get()).isEqualTo(Map.of("mode", "f", "was", Map.of("a", new java.math.BigDecimal("1"))));
	}

	@Test
	@DisplayName("binding by name, in another order")
	void by_name() {
		PlsqlOut<String> jIo = PlsqlOut.of(null);
		PlsqlOut<Boolean> bOut = new PlsqlOut<>();

		assertThat(pkg(MixedByName.class).g(bOut, jIo, "n")).isNull();

		assertThat(bOut.get()).isNull();
		assertThat(jIo.get()).isEqualTo("{\"mode\":\"n\",\"was\":null}");
	}

	@Test
	@DisplayName("validate passes, with every driver")
	void validate() {
		PlsqlPackages.validate(mixed());
		PlsqlPackages.validate(pkg(MixedByName.class));
	}
}
