package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * An {@code NCLOB}, as a parameter and as an attribute, with characters beyond Latin and an emoji, above 32 KB, both
 * ways: sent in a temporary {@code NCLOB}, in the national character set, rather than a {@code CLOB} in the database's,
 * where a database of a character set other than Unicode would lose what it cannot hold, as Oracle documents (#215).
 */
class NationalLobTest extends OracleIntegrationTest {

	public record Note(String text) {
	}

	@PlsqlPackage("NLB_PKG")
	interface Lobs {
		@PlsqlRoutine("LENGTH_OF") Long lengthOf(String text);
		@PlsqlRoutine("ECHO") String echo(String text);
		@PlsqlRoutine("INOUT_SAME") void inOutSame(PlsqlOut<String> text);
		@PlsqlRoutine("NOTE_ECHO") Note noteEcho(Note note);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE nlb_note_t AS OBJECT (text NCLOB)",
				"CREATE OR REPLACE PACKAGE nlb_pkg AS FUNCTION length_of(p_text NCLOB) RETURN NUMBER;"
						+ " FUNCTION echo(p_text NCLOB) RETURN NCLOB; PROCEDURE inout_same(p_text IN OUT NCLOB);"
						+ " FUNCTION note_echo(p_note nlb_note_t) RETURN nlb_note_t; END;",
				"CREATE OR REPLACE PACKAGE BODY nlb_pkg AS"
						+ " FUNCTION length_of(p_text NCLOB) RETURN NUMBER IS BEGIN RETURN DBMS_LOB.GETLENGTH(p_text); END;"
						+ " FUNCTION echo(p_text NCLOB) RETURN NCLOB IS BEGIN RETURN p_text; END;"
						+ " PROCEDURE inout_same(p_text IN OUT NCLOB) IS BEGIN NULL; END;"
						+ " FUNCTION note_echo(p_note nlb_note_t) RETURN nlb_note_t IS BEGIN RETURN p_note; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE nlb_pkg", "DROP TYPE nlb_note_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private static final String TEXT = ("中文 ação 😀 ").repeat(5_000);

	private final Lobs lobs = pkg(Lobs.class);

	@Test
	@DisplayName("an NCLOB IN, IN OUT and return value above 32 KB, with CJK, accents and an emoji, whole")
	void a_parameter() {
		assertThat(lobs.echo(TEXT)).isEqualTo(TEXT);
		PlsqlOut<String> inOut = PlsqlOut.of(TEXT);
		lobs.inOutSame(inOut);
		assertThat(inOut.get()).isEqualTo(TEXT);
		assertThat(lobs.lengthOf("中")).isEqualTo(1);
	}

	@Test
	@DisplayName("an NCLOB attribute of an OBJECT above 32 KB, with CJK, accents and an emoji, both ways")
	void an_attribute() {
		assertThat(lobs.noteEcho(new Note(TEXT)).text()).isEqualTo(TEXT);
	}
}
