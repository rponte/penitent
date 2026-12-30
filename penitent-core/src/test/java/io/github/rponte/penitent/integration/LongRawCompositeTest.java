package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code LONG RAW} inside a composite (#124), which Oracle and the driver do not carry: a RECORD's field fails with
 * {@code ORA-00600} on the server when read and {@code ORA-17072} in the driver when sent, a collection's element with
 * {@code ORA-17072} when sent, whatever the value but {@code NULL}. Refused before the call and by {@code validate},
 * naming the way out. A collection of {@code LONG RAW} read works, and is kept.
 */
class LongRawCompositeTest extends OracleIntegrationTest {

	private static final String FIELD = "BYTES of PENITENT_IT_CORE.LRC_PKG.NOTE, which Note.bytes maps, is a LONG RAW, which"
			+ " Oracle does not carry in a RECORD: read, it fails with ORA-00600 on the server, and sent, with ORA-17072"
			+ " in the driver; declare the field a RAW(32767) or a BLOB";

	private static final String ELEMENT = "is a collection whose element is a LONG RAW, which the driver does not"
			+ " send, ORA-17072 whatever its size: declare the element a RAW(32767) or a BLOB; a collection of LONG RAW"
			+ " read works";

	public record Note(byte[] bytes) {
	}

	@PlsqlPackage("LRC_PKG")
	interface ReadNote {
		@PlsqlRoutine("NOTE_OF") Note noteOf();
	}

	@PlsqlPackage("LRC_PKG")
	interface SendNote {
		@PlsqlRoutine("NOTE_LENGTH") Long noteLength(Note note);
	}

	@PlsqlPackage("LRC_PKG")
	interface SendList {
		@PlsqlRoutine("LIST_LENGTH") Long listLength(List<byte[]> list);
	}

	@PlsqlPackage("LRC_PKG")
	interface InOutList {
		@PlsqlRoutine("LIST_INOUT") void listInOut(PlsqlOut<List<byte[]>> list);
	}

	@PlsqlPackage("LRC_PKG")
	interface ReadList {
		@PlsqlRoutine("LIST_OF") List<byte[]> listOf();

		@PlsqlRoutine("LIST_OUT") void listOut(PlsqlOut<List<byte[]>> list);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE PACKAGE lrc_pkg AS TYPE note IS RECORD (bytes LONG RAW);"
				+ " TYPE raws IS TABLE OF LONG RAW;"
				+ " FUNCTION note_of RETURN note; FUNCTION note_length(p_note note) RETURN NUMBER;"
				+ " FUNCTION list_of RETURN raws; PROCEDURE list_out(p_list OUT raws);"
				+ " FUNCTION list_length(p_list raws) RETURN NUMBER; PROCEDURE list_inout(p_list IN OUT raws); END;",
				"CREATE OR REPLACE PACKAGE BODY lrc_pkg AS"
						+ " FUNCTION note_of RETURN note IS n note; BEGIN n.bytes := HEXTORAW('CAFE'); RETURN n; END;"
						+ " FUNCTION note_length(p_note note) RETURN NUMBER IS BEGIN"
						+ " RETURN UTL_RAW.LENGTH(p_note.bytes); END;"
						+ " FUNCTION list_of RETURN raws IS BEGIN RETURN raws(HEXTORAW('CAFE'), NULL); END;"
						+ " PROCEDURE list_out(p_list OUT raws) IS BEGIN p_list := raws(HEXTORAW('BEEF')); END;"
						+ " FUNCTION list_length(p_list raws) RETURN NUMBER IS BEGIN RETURN p_list.COUNT; END;"
						+ " PROCEDURE list_inout(p_list IN OUT raws) IS BEGIN NULL; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE lrc_pkg");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private static void refused(Object proxy, Runnable call, String message) {
		assertThatThrownBy(call::run).isInstanceOf(PlsqlMappingException.class).hasMessageEndingWith(message);
		assertThatThrownBy(() -> PlsqlPackages.validate(proxy)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
	}

	@Test
	@DisplayName("a RECORD with a LONG RAW field, read and sent: refused before the call and by validate")
	void a_record_field() {
		ReadNote read = pkg(ReadNote.class);
		refused(read, read::noteOf, FIELD);
		SendNote send = pkg(SendNote.class);
		refused(send, () -> send.noteLength(new Note(new byte[] { 1 })), FIELD);
	}

	@Test
	@DisplayName("a collection of LONG RAW sent, as an IN and an IN OUT: refused before the call and by validate")
	void a_collection_sent() {
		SendList send = pkg(SendList.class);
		refused(send, () -> send.listLength(List.of(new byte[] { 1 })), ELEMENT);
		InOutList inOut = pkg(InOutList.class);
		refused(inOut, () -> inOut.listInOut(PlsqlOut.of(List.of(new byte[] { 1 }))), ELEMENT);
	}

	@Test
	@DisplayName("a collection of LONG RAW read, as a return value and an OUT, with a NULL element: works")
	void a_collection_read() {
		assumePackageTypesBound();
		ReadList read = pkg(ReadList.class);
		List<byte[]> list = read.listOf();
		assertThat(list).hasSize(2);
		assertThat(list.get(0)).isEqualTo(new byte[] { (byte) 0xCA, (byte) 0xFE });
		assertThat(list.get(1)).isNull();
		PlsqlOut<List<byte[]>> out = new PlsqlOut<>();
		read.listOut(out);
		assertThat(out.get()).singleElement().satisfies(b -> assertThat(Arrays.equals(b, new byte[] { (byte) 0xBE,
				(byte) 0xEF })).isTrue());
		PlsqlPackages.validate(read);
	}
}
