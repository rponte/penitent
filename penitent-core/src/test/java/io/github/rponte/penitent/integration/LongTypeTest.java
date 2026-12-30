package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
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
 * {@code LONG} and {@code LONG RAW}, Oracle's legacy types for long text and bytes (#124): as a parameter, a return
 * value, an {@code OUT} and an {@code IN OUT}, up to the 32,767 bytes PL/SQL holds; a {@code LONG} field of a RECORD and
 * element of a collection, up to the 32,760 of a PL/SQL {@code LONG} variable; and a cursor's column, of any size, with
 * a column after it, as {@code ALL_VIEWS.TEXT}.
 */
class LongTypeTest extends OracleIntegrationTest {

	private static final int PLSQL_LIMIT = 32_767;
	private static final int LONG_VARIABLE_LIMIT = 32_760;
	private static final int COLUMN_SIZE = 2_000_000;

	public record Row(Long id, String text, String after) {
	}

	public record RawRow(Long id, byte[] bytes, String after) {
	}

	public record ViewText(String viewName, String text) {
	}

	public record Note(String text) {
	}

	@PlsqlPackage("LNG_PKG")
	interface Longs {
		@PlsqlRoutine("TEXT_LENGTH") Long textLength(String text);
		@PlsqlRoutine("TEXT_OF") String textOf(String text);
		@PlsqlRoutine("TEXT_OUT") void textOut(String text, PlsqlOut<String> out);
		@PlsqlRoutine("TEXT_INOUT") void textInOut(PlsqlOut<String> text);
		@PlsqlRoutine("BYTES_LENGTH") Long bytesLength(byte[] bytes);
		@PlsqlRoutine("BYTES_OF") byte[] bytesOf(byte[] bytes);
		@PlsqlRoutine("BYTES_OUT") void bytesOut(byte[] bytes, PlsqlOut<byte[]> out);
		@PlsqlRoutine("BYTES_INOUT") void bytesInOut(PlsqlOut<byte[]> bytes);
		@PlsqlRoutine("NOTE_OF") Note noteOf(String text);
		@PlsqlRoutine("NOTE_TEXT") String noteText(Note note);
		@PlsqlRoutine("NOTES_OF") List<String> notesOf(String text);
		@PlsqlRoutine("ROWS") List<Row> rows();
		@PlsqlRoutine("TEXTS") List<String> texts();
		@PlsqlRoutine("RAW_ROWS") List<RawRow> rawRows();
		@PlsqlRoutine("VIEW_TEXT") List<ViewText> viewText();
	}

	/** A RECORD's LONG field read into a date: a text, whose format only the developer knows (#199). */
	public record DatedNote(java.time.LocalDate text) {
	}

	@PlsqlPackage("LNG_PKG")
	interface NoteAsDate {
		@PlsqlRoutine("NOTE_OF") DatedNote noteOf(String text);
	}

	/** A LONG RAW read into a String, which came back as hexadecimal text before #124. */
	@PlsqlPackage("LNG_PKG")
	interface BytesAsText {
		@PlsqlRoutine("BYTES_OF") String bytesOf(byte[] bytes);

		@PlsqlRoutine("BYTES_LENGTH") Long bytesLength(String bytes);
	}

	private final Longs longs = pkg(Longs.class);

	@BeforeAll
	static void create() throws SQLException {
		StringBuilder view = new StringBuilder("CREATE OR REPLACE VIEW lng_big_v AS SELECT 1 x FROM dual");
		while (view.length() < 40_000) {
			view.append(" UNION ALL SELECT 1 x FROM dual");
		}
		execute("CREATE TABLE lng_text (id NUMBER, text LONG, after VARCHAR2(10))",
				"CREATE TABLE lng_raw (id NUMBER, bytes LONG RAW, after VARCHAR2(10))", view.toString(),
				"CREATE OR REPLACE PACKAGE lng_pkg AS"
						+ " TYPE note IS RECORD (text LONG); TYPE notes IS TABLE OF LONG;"
						+ " FUNCTION text_length(p_text LONG) RETURN NUMBER;"
						+ " FUNCTION text_of(p_text VARCHAR2) RETURN LONG;"
						+ " PROCEDURE text_out(p_text VARCHAR2, p_out OUT LONG);"
						+ " PROCEDURE text_inout(p_text IN OUT LONG);"
						+ " FUNCTION bytes_length(p_bytes LONG RAW) RETURN NUMBER;"
						+ " FUNCTION bytes_of(p_bytes RAW) RETURN LONG RAW;"
						+ " PROCEDURE bytes_out(p_bytes RAW, p_out OUT LONG RAW);"
						+ " PROCEDURE bytes_inout(p_bytes IN OUT LONG RAW);"
						+ " FUNCTION note_of(p_text VARCHAR2) RETURN note;"
						+ " FUNCTION note_text(p_note note) RETURN VARCHAR2;"
						+ " FUNCTION notes_of(p_text VARCHAR2) RETURN notes;"
						+ " FUNCTION rows RETURN SYS_REFCURSOR; FUNCTION texts RETURN SYS_REFCURSOR;"
						+ " FUNCTION raw_rows RETURN SYS_REFCURSOR; FUNCTION view_text RETURN SYS_REFCURSOR; END;",
				"CREATE OR REPLACE PACKAGE BODY lng_pkg AS"
						+ " FUNCTION text_length(p_text LONG) RETURN NUMBER IS BEGIN RETURN LENGTHB(p_text); END;"
						+ " FUNCTION text_of(p_text VARCHAR2) RETURN LONG IS BEGIN RETURN p_text; END;"
						+ " PROCEDURE text_out(p_text VARCHAR2, p_out OUT LONG) IS BEGIN p_out := p_text; END;"
						+ " PROCEDURE text_inout(p_text IN OUT LONG) IS BEGIN p_text := UPPER(p_text); END;"
						+ " FUNCTION bytes_length(p_bytes LONG RAW) RETURN NUMBER IS BEGIN"
						+ " RETURN UTL_RAW.LENGTH(p_bytes); END;"
						+ " FUNCTION bytes_of(p_bytes RAW) RETURN LONG RAW IS BEGIN RETURN p_bytes; END;"
						+ " PROCEDURE bytes_out(p_bytes RAW, p_out OUT LONG RAW) IS BEGIN p_out := p_bytes; END;"
						+ " PROCEDURE bytes_inout(p_bytes IN OUT LONG RAW) IS BEGIN"
						+ " p_bytes := UTL_RAW.BIT_COMPLEMENT(p_bytes); END;"
						+ " FUNCTION note_of(p_text VARCHAR2) RETURN note IS n note; BEGIN n.text := p_text; RETURN n; END;"
						+ " FUNCTION note_text(p_note note) RETURN VARCHAR2 IS BEGIN RETURN p_note.text; END;"
						+ " FUNCTION notes_of(p_text VARCHAR2) RETURN notes IS BEGIN RETURN notes(p_text, NULL); END;"
						+ " FUNCTION rows RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT id, text, after FROM lng_text ORDER BY id; RETURN c; END;"
						+ " FUNCTION texts RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT text FROM lng_text ORDER BY id; RETURN c; END;"
						+ " FUNCTION raw_rows RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT id, bytes, after FROM lng_raw ORDER BY id; RETURN c; END;"
						+ " FUNCTION view_text RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT view_name, text FROM user_views WHERE view_name = 'LNG_BIG_V'; RETURN c;"
						+ " END; END;");
		try (Connection c = DATA_SOURCE.getConnection();
				PreparedStatement text = c.prepareStatement("INSERT INTO lng_text VALUES (?, ?, 'after')");
				PreparedStatement raw = c.prepareStatement("INSERT INTO lng_raw VALUES (?, ?, 'after')")) {
			int[][] rows = { { 1, 10 }, { 2, 40_000 }, { 3, COLUMN_SIZE } };
			for (int[] row : rows) {
				text.setInt(1, row[0]);
				text.setCharacterStream(2, new java.io.StringReader(text(row[1])), row[1]);
				text.executeUpdate();
				raw.setInt(1, row[0]);
				raw.setBinaryStream(2, new java.io.ByteArrayInputStream(bytes(row[1])), row[1]);
				raw.executeUpdate();
			}
			text.setInt(1, 4);
			text.setNull(2, java.sql.Types.LONGVARCHAR);
			text.executeUpdate();
			raw.setInt(1, 4);
			raw.setNull(2, java.sql.Types.LONGVARBINARY);
			raw.executeUpdate();
		}
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE lng_pkg", "DROP TABLE lng_text", "DROP TABLE lng_raw", "DROP VIEW lng_big_v");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	/** A text of {@code length} characters, one byte each, that is not one letter repeated. */
	private static String text(int length) {
		StringBuilder text = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			text.append((char) ('a' + i % 26));
		}
		return text.toString();
	}

	private static byte[] bytes(int length) {
		byte[] bytes = new byte[length];
		for (int i = 0; i < length; i++) {
			bytes[i] = (byte) i;
		}
		return bytes;
	}

	@Test
	@DisplayName("LONG as IN, return value, OUT and IN OUT: up to 32,767 bytes, and null")
	void long_as_parameters() {
		for (int length : new int[] { 1, LONG_VARIABLE_LIMIT, PLSQL_LIMIT }) {
			String text = text(length);
			assertThat(longs.textLength(text)).isEqualTo(length);
			assertThat(longs.textOf(text)).isEqualTo(text);
			PlsqlOut<String> out = new PlsqlOut<>();
			longs.textOut(text, out);
			assertThat(out.get()).isEqualTo(text);
		}
		// an IN OUT goes up to 32,766 bytes: from 32,767 on, the driver binds the text as a CLOB
		PlsqlOut<String> inOut = PlsqlOut.of(text(PLSQL_LIMIT - 1));
		longs.textInOut(inOut);
		assertThat(inOut.get()).isEqualTo(text(PLSQL_LIMIT - 1).toUpperCase(java.util.Locale.ROOT));

		assertThat(longs.textLength(null)).isNull();
		assertThat(longs.textOf(null)).isNull();
		PlsqlOut<String> nullOut = new PlsqlOut<>();
		longs.textOut(null, nullOut);
		assertThat(nullOut.get()).isNull();
		PlsqlOut<String> nullInOut = PlsqlOut.of(null);
		longs.textInOut(nullInOut);
		assertThat(nullInOut.get()).isNull();
	}

	@Test
	@DisplayName("LONG RAW as IN, return value, OUT and IN OUT: up to 32,767 bytes, and null")
	void long_raw_as_parameters() {
		for (int length : new int[] { 1, LONG_VARIABLE_LIMIT, PLSQL_LIMIT }) {
			byte[] bytes = bytes(length);
			assertThat(longs.bytesLength(bytes)).isEqualTo(length);
			assertThat(longs.bytesOf(bytes)).isEqualTo(bytes);
			PlsqlOut<byte[]> out = new PlsqlOut<>();
			longs.bytesOut(bytes, out);
			assertThat(out.get()).isEqualTo(bytes);
		}
		byte[] sent = bytes(PLSQL_LIMIT - 1);
		PlsqlOut<byte[]> inOut = PlsqlOut.of(sent.clone());
		longs.bytesInOut(inOut);
		byte[] complement = sent.clone();
		for (int i = 0; i < complement.length; i++) {
			complement[i] = (byte) ~complement[i];
		}
		assertThat(inOut.get()).isEqualTo(complement);

		assertThat(longs.bytesLength(null)).isNull();
		assertThat(longs.bytesOf(null)).isNull();
		PlsqlOut<byte[]> nullInOut = PlsqlOut.of(null);
		longs.bytesInOut(nullInOut);
		assertThat(nullInOut.get()).isNull();
	}

	/**
	 * Before 18c, a RECORD's LONG field, read and sent, is refused before the call and by {@code validate} (#341):
	 * Oracle 12.2 carried 100 bytes, and from 255 on, read, it failed with {@code ORA-00600 [kopp2pic661]} and
	 * {@code ORA-07445}, which closed the connection, and sent, with {@code ORA-17072} in the driver.
	 */
	private static final String FIELD_BEFORE_18C = "TEXT of PENITENT_IT_CORE.LNG_PKG.NOTE, which Note.text maps, is a"
			+ " LONG, which Oracle before 18c does not carry in a RECORD: read, from a few hundred bytes on, it fails"
			+ " with ORA-00600 on the server, which closes the connection, and sent, with ORA-17072 in the driver;"
			+ " declare the field a VARCHAR2(32767) or a CLOB";

	@Test
	@DisplayName("a LONG field of a RECORD and element of a collection: up to the 32,760 bytes of a PL/SQL LONG;"
			+ " before 18c, the RECORD's field refused before the call")
	void long_in_a_record_and_a_collection() {
		assumePackageTypesBound();
		String text = text(LONG_VARIABLE_LIMIT);
		assertThat(longs.notesOf(text)).containsExactly(text, null);
		if (DATABASE_MAJOR_VERSION < 18) {
			assertThatThrownBy(() -> longs.noteOf("a")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageEndingWith(FIELD_BEFORE_18C);
			assertThatThrownBy(() -> longs.noteText(new Note("a"))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageEndingWith(FIELD_BEFORE_18C);
			return;
		}
		assertThat(longs.noteOf(text).text()).isEqualTo(text);
		assertThat(longs.noteText(new Note(text))).isEqualTo(text);
		assertThat(longs.noteOf(null).text()).isNull();
		assertThat(longs.notesOf(text)).containsExactly(text, null);
	}

	@Test
	@DisplayName("a cursor's LONG and LONG RAW column of any size, a column after it, and null")
	void cursor_columns() {
		assertThat(longs.rows()).extracting(r -> r.text() == null ? null : r.text().length(), Row::after)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(10, "after"),
						org.assertj.core.groups.Tuple.tuple(40_000, "after"),
						org.assertj.core.groups.Tuple.tuple(COLUMN_SIZE, "after"),
						org.assertj.core.groups.Tuple.tuple(null, "after"));
		assertThat(longs.rows().get(2).text()).isEqualTo(text(COLUMN_SIZE));
		assertThat(longs.texts()).extracting(t -> t == null ? null : t.length())
				.containsExactly(10, 40_000, COLUMN_SIZE, null);

		List<RawRow> raw = longs.rawRows();
		assertThat(raw).extracting(r -> r.bytes() == null ? null : r.bytes().length, RawRow::after)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(10, "after"),
						org.assertj.core.groups.Tuple.tuple(40_000, "after"),
						org.assertj.core.groups.Tuple.tuple(COLUMN_SIZE, "after"),
						org.assertj.core.groups.Tuple.tuple(null, "after"));
		assertThat(Arrays.equals(raw.get(2).bytes(), bytes(COLUMN_SIZE))).isTrue();
	}

	@Test
	@DisplayName("ALL_VIEWS.TEXT, a LONG of the dictionary, of a view above 32 KB")
	void the_dictionary() {
		assertThat(longs.viewText()).singleElement().satisfies(v -> {
			assertThat(v.viewName()).isEqualTo("LNG_BIG_V");
			assertThat(v.text()).startsWith("SELECT 1 x FROM dual UNION ALL").hasSizeGreaterThan(32_767);
		});
	}

	@Test
	@DisplayName("a LONG RAW into a String: refused before the call, sent and read, where it came back as hexadecimal")
	void long_raw_as_text() {
		BytesAsText asText = pkg(BytesAsText.class);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> asText.bytesOf(new byte[] { 1, 2, (byte) 255 }))
				.isInstanceOf(io.github.rponte.penitent.exception.PlsqlMappingException.class)
				.hasMessage("bytesOf(byte[]): the return value of PENITENT_IT_CORE.LNG_PKG.BYTES_OF is a LONG RAW, and a"
						+ " String would be read from it as hexadecimal, \"1A\" for one byte: declare a byte[], and read"
						+ " it as new String(bytes, StandardCharsets.UTF_8), or HexFormat.of().formatHex(bytes) for"
						+ " hexadecimal");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> asText.bytesLength("01FF"))
				.isInstanceOf(io.github.rponte.penitent.exception.PlsqlMappingException.class)
				.hasMessageStartingWith("bytesLength(String): P_BYTES of PENITENT_IT_CORE.LNG_PKG.BYTES_LENGTH is a LONG RAW,"
						+ " and Oracle would read a String as hexadecimal");
	}

	@Test
	@DisplayName("a RECORD's LONG field, which the dictionary names PL/SQL LONG, is a text: read into a date, refused")
	void a_long_field_is_a_text() {
		NoteAsDate asDate = pkg(NoteAsDate.class);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> asDate.noteOf("2026-11-30"))
				.isInstanceOf(io.github.rponte.penitent.exception.PlsqlMappingException.class)
				.hasMessageContaining("TEXT of PENITENT_IT_CORE.LNG_PKG.NOTE, which DatedNote.text maps, is a LONG, and"
						+ " a LocalDate would be written into its text and read from it by a format the text does not"
						+ " state");
	}

	@Test
	@DisplayName("validate passes LONG and LONG RAW on every path; before 18c, it refuses a RECORD's LONG field")
	void validate() {
		if (DATABASE_MAJOR_VERSION < 18) {
			assertThatThrownBy(() -> PlsqlPackages.validate(longs)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("2 methods of").hasMessageContaining(FIELD_BEFORE_18C);
			return;
		}
		assertThatCode(() -> PlsqlPackages.validate(longs)).doesNotThrowAnyException();
	}
}
