package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.mock.TestDatabase;

/**
 * Whether two JSON texts are the same document, as the library tells in PL/SQL (#345), on every version: as
 * {@code JSON_EQUAL}, from 18c on, tells, which 12.2 lacks. Each text is built in the database, a character beyond
 * ASCII by {@code UNISTR} or by a JSON escape in ASCII, so that no client's character set takes part.
 */
class JsonDocumentsTest {

	/** Two texts, as SQL expressions, and whether they are the same document. */
	private record Case(String name, String cameIn, String expected, boolean same) {
	}

	private static final String CEDILLA = "TO_CHAR(UNISTR('\\00E7'))";

	/** 32,767 times {@code x}, the most RPAD gives in PL/SQL, as a CLOB to add to. */
	private static final String X_32767 = "TO_CLOB(l_repeat('x', 32767))";

	/**
	 * {@code l_repeat(p_char, p_times)}: {@code p_char} {@code p_times} times. A function of the block, so that PL/SQL
	 * builds a long text as the block runs: a literal {@code RPAD('x', 32767, 'x')} it works out as it compiles the
	 * block, which each case's block pays anew, about 1.2 s for 100,000 characters on 26ai, against 3 ms run (#692).
	 */
	private static final String REPEAT = """
			    FUNCTION l_repeat(p_char VARCHAR2, p_times PLS_INTEGER) RETURN VARCHAR2 IS
			    BEGIN
			      RETURN RPAD(p_char, p_times, p_char);
			    END l_repeat;
			""";

	/**
	 * A long string, the same and another, in an object and in an array: on 12.2 in AL32UTF8, {@code get_Clob} read
	 * a string past 512 characters whose start is ASCII as empty, without an error, so that any two were the same
	 * (#381). {@code text} and {@code other} are SQL expressions of the string's characters, as JSON writes them.
	 */
	private static List<Case> long_strings(String name, String text, String other) {
		return List.of(
				new Case(name + ", the same, in an object", object(text), object(text), true),
				new Case(name + ", another, in an object", object(text), object(other), false),
				new Case(name + ", the same, in an array", array(text), array(text), true),
				new Case(name + ", another, in an array", array(text), array(other), false));
	}

	private static String object(String text) {
		return "'{\"a\":\"' || " + text + " || '\"}'";
	}

	private static String array(String text) {
		return "'[\"' || " + text + " || '\"]'";
	}

	private static final List<Case> CASES = java.util.stream.Stream.of(List.of(
			new Case("member order, spacing and a number's form", "'{\"a\":1,\"b\":[1,2]}'",
					"'{ \"b\" : [1, 2], \"a\" : 1.0 }'", true),
			new Case("the order of an array's elements", "'{\"a\":1,\"b\":[1,2]}'", "'{\"a\":1,\"b\":[2,1]}'", false),
			new Case("lax syntax", "'{a:1}'", "'{\"a\":1}'", true),
			new Case("single quotes", "'{''a'':''x''}'", "'{\"a\":\"x\"}'", true),
			new Case("a number written otherwise", "'[1, 100, -0]'", "'[1e0, 1e2, 0]'", true),
			new Case("a string and a number", "'[1,\"1\"]'", "'[1,1]'", false),
			new Case("a scalar at the top", "'\"A\"'", "'\"\\u0041\"'", true),
			new Case("the JSON null", "'null'", "'null'", true),
			new Case("the empty string", "'\"\"'", "'\"\"'", true),
			new Case("the empty string and null", "'\"\"'", "'null'", false),
			new Case("true and the string true", "'true'", "'\"true\"'", false),
			new Case("empty objects", "'{}'", "'{ }'", true),
			new Case("an empty object and an empty array", "'{}'", "'[]'", false),
			new Case("an empty object nested", "'{\"a\":{}}'", "'{\"a\":{}}'", true),
			new Case("an empty object and an empty array nested", "'{\"a\":[]}'", "'{\"a\":{}}'", false),
			new Case("a member null and none", "'{\"a\":null}'", "'{}'", false),
			new Case("an object with one member more", "'{}'", "'{\"a\":1}'", false),
			new Case("an array with one element more", "'[1,2]'", "'[1,2,3]'", false),
			new Case("nested", "'{\"a\":{\"b\":[{\"c\":1}]}}'", "'{\"a\":{\"b\":[{\"c\":1.00}]}}'", true),
			new Case("a text that is not JSON", "'not json'", "'not json'", false),
			new Case("SQL NULL", "NULL", "'null'", false),
			new Case("escapes", "'\"a\\nb\"'", "'\"a\\u000Ab\"'", true),
			new Case("a character beyond ASCII, raw on both sides", "'\"' || " + CEDILLA + " || '\"'",
					"'\"' || " + CEDILLA + " || '\"'", true),
			new Case("a character beyond ASCII, raw and escaped", "'\"' || " + CEDILLA + " || '\"'", "'\"\\u00e7\"'",
					true),
			new Case("a character beyond ASCII and another", "'\"' || " + CEDILLA + " || '\"'", "'\"c\"'", false),
			new Case("two escapes beyond the character set", "'\"\\u65e5\"'", "'\"\\u672c\"'", false),
			new Case("an escape beyond the character set, twice", "'\"\\u65e5\"'", "'\"\\u65e5\"'", true),
			new Case("a key beyond ASCII, raw and escaped", "'{\"' || " + CEDILLA + " || '\":1}'", "'{\"\\u00e7\":1}'",
					true),
			new Case("two keys beyond the character set", "'{\"\\u65e5\":1}'", "'{\"\\u672c\":1}'", false),
			new Case("a long text, the same", "'[\"' || TO_CLOB(l_repeat('x', 32767)) || l_repeat('y', 8000) || '\"]'",
					"'[\"' || TO_CLOB(l_repeat('x', 32767)) || l_repeat('y', 8000) || '\"]'", true),
			new Case("a long text, its last character another",
					"'[\"' || TO_CLOB(l_repeat('x', 32767)) || l_repeat('y', 8000) || '\"]'",
					"'[\"' || TO_CLOB(l_repeat('x', 32767)) || l_repeat('y', 7999) || 'z\"]'", false)),
			long_strings("512 ASCII characters", "l_repeat('x', 512)", "l_repeat('x', 511) || 'z'"),
			long_strings("513 ASCII characters", "l_repeat('x', 513)", "l_repeat('x', 512) || 'z'"),
			long_strings("100,000 ASCII characters",
					X_32767 + " || l_repeat('x', 32767) || l_repeat('x', 32767) || l_repeat('x', 1699)",
					X_32767 + " || l_repeat('x', 32767) || l_repeat('x', 32767) || l_repeat('x', 1698) || 'z'"),
			long_strings("40,000 ASCII characters and one beyond",
					X_32767 + " || l_repeat('x', 7233) || " + CEDILLA,
					X_32767 + " || l_repeat('x', 7233) || 'c'"),
			long_strings("600 ASCII characters escaped",
					"REPLACE(RPAD('#', 600, '#'), '#', '\\u0041')",
					"REPLACE(RPAD('#', 599, '#'), '#', '\\u0041') || '\\u0042'"))
			.flatMap(List::stream).toList();

	@Test
	@DisplayName("each pair as the library tells it, on every version")
	void tells_them() throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() >= 12,
					"JSON_OBJECT_T exists from 12.2 on: 11.2 compares in Java");
			List<String> wrong = new ArrayList<>();
			for (Case each : CASES) {
				if (same(connection, each, false) != each.same()) {
					wrong.add(each.name());
				}
			}
			assertThat(wrong).isEmpty();
		}
	}

	@Test
	@DisplayName("from 18c on, each pair as JSON_EQUAL tells it, both texts wrapped in an object, SQL NULL no document,"
			+ " as the mocks told it before #345")
	void as_json_equal() throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() >= 18, "JSON_EQUAL exists from 18c on");
			List<String> different = new ArrayList<>();
			for (Case each : CASES) {
				if (same(connection, each, true) != same(connection, each, false)) {
					different.add(each.name());
				}
			}
			assertThat(different).isEmpty();
		}
	}

	/** What the driver's parser does not read, which the database does: refused in Java, on Oracle 11.2 (#707). */
	private static final List<String> NOT_READ_IN_JAVA = List.of("lax syntax", "single quotes",
			"a text that is not JSON");

	@Test
	@DisplayName("in Java, as on Oracle 11.2 (#707): each pair as the PL/SQL tells it, but what the driver's parser does"
			+ " not read, refused")
	void in_java() throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection()) {
			List<String> wrong = new ArrayList<>();
			List<String> refused = new ArrayList<>();
			for (Case each : CASES) {
				String[] texts = texts(connection, each);
				try {
					if (JsonDocuments.same(texts[0], texts[1]) != each.same()) {
						wrong.add(each.name());
					}
				} catch (io.github.rponte.penitent.internal.convert.ScalarCodec.ConversionException e) {
					refused.add(each.name());
				}
			}
			assertThat(wrong).isEmpty();
			assertThat(refused).containsExactlyElementsOf(NOT_READ_IN_JAVA);
		}
	}

	/** A case's two texts, as the database builds them. */
	private static String[] texts(Connection connection, Case each) throws SQLException {
		try (CallableStatement call = connection.prepareCall("DECLARE\n" + REPEAT + "BEGIN\n  ? := " + each.cameIn()
				+ ";\n  ? := " + each.expected() + ";\nEND;")) {
			call.registerOutParameter(1, Types.CLOB);
			call.registerOutParameter(2, Types.CLOB);
			call.execute();
			return new String[] { call.getString(1), call.getString(2) };
		}
	}

	private static boolean same(Connection connection, Case each, boolean jsonEqual) throws SQLException {
		String compared = jsonEqual
				// SQL NULL no document, as the stubs had it before #345
				? "SELECT COUNT(*) INTO l_same FROM DUAL WHERE l_came_in IS NOT NULL AND JSON_EQUAL(JSON_OBJECT('v'"
						+ " VALUE l_came_in FORMAT JSON RETURNING CLOB), JSON_OBJECT('v' VALUE l_expected FORMAT JSON"
						+ " RETURNING CLOB));\n"
				: "l_same := CASE WHEN l_penitent_same_document(l_came_in, l_expected) THEN 1 ELSE 0 END;\n";
		// the texts assigned as the block runs, outside the handler of JSON_EQUAL's errors, as when they were declared
		String block = "DECLARE\n  l_came_in CLOB;\n  l_expected CLOB;\n  l_same PLS_INTEGER;\n" + REPEAT
				+ JsonDocuments.sameDocument(connection.getMetaData().getDatabaseMajorVersion() < 18) + "BEGIN\n  l_came_in := "
				+ each.cameIn() + ";\n  l_expected := " + each.expected() + ";\n  BEGIN\n  " + compared
				+ "  ? := l_same;\n" + (jsonEqual ? "  EXCEPTION\n    WHEN OTHERS THEN\n      ? := 0;\n" : "")
				+ "  END;\nEND;";
		try (CallableStatement call = connection.prepareCall(block)) {
			call.registerOutParameter(1, Types.INTEGER);
			if (jsonEqual) {
				call.registerOutParameter(2, Types.INTEGER);
			}
			call.execute();
			return call.getInt(1) == 1 || jsonEqual && call.getInt(2) == 1;
		}
	}
}
