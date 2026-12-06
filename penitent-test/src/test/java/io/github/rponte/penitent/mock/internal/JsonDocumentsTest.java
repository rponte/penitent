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

	private static final List<Case> CASES = List.of(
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
			new Case("a long text, the same", "'[\"' || TO_CLOB(RPAD('x', 32767, 'x')) || RPAD('y', 8000, 'y') || '\"]'",
					"'[\"' || TO_CLOB(RPAD('x', 32767, 'x')) || RPAD('y', 8000, 'y') || '\"]'", true),
			new Case("a long text, its last character another",
					"'[\"' || TO_CLOB(RPAD('x', 32767, 'x')) || RPAD('y', 8000, 'y') || '\"]'",
					"'[\"' || TO_CLOB(RPAD('x', 32767, 'x')) || RPAD('y', 7999, 'y') || 'z\"]'", false));

	@Test
	@DisplayName("each pair as the library tells it, on every version")
	void tells_them() throws SQLException {
		try (Connection connection = TestDatabase.pool().getConnection()) {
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

	private static boolean same(Connection connection, Case each, boolean jsonEqual) throws SQLException {
		String compared = jsonEqual
				// SQL NULL no document, as the stubs had it before #345
				? "SELECT COUNT(*) INTO l_same FROM DUAL WHERE l_came_in IS NOT NULL AND JSON_EQUAL(JSON_OBJECT('v'"
						+ " VALUE l_came_in FORMAT JSON RETURNING CLOB), JSON_OBJECT('v' VALUE l_expected FORMAT JSON"
						+ " RETURNING CLOB));\n"
				: "l_same := CASE WHEN l_penitent_same_document(l_came_in, l_expected) THEN 1 ELSE 0 END;\n";
		String block = "DECLARE\n  l_came_in CLOB := " + each.cameIn() + ";\n  l_expected CLOB := " + each.expected()
				+ ";\n  l_same PLS_INTEGER;\n" + JsonDocuments.SAME_DOCUMENT + "BEGIN\n  " + compared + "  ? := l_same;\n"
				+ (jsonEqual ? "EXCEPTION\n  WHEN OTHERS THEN\n    ? := 0;\n" : "") + "END;";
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
