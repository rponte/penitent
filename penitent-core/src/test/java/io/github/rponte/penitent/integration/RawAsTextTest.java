package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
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
 * A {@code RAW} or a {@code LONG RAW} declared as a {@code String} (#124): Oracle would read a text as hexadecimal and
 * give bytes back as hexadecimal, {@code "CAFE"} as two bytes, where the developer may mean the text's own bytes, so
 * it is refused, both ways, on every path, before any value and by {@code validate}: a return value, an {@code OUT}, an
 * {@code IN OUT}, an {@code IN}, a cursor's column, a collection's element, an OBJECT's attribute and a RECORD's field.
 * A return value and an {@code OUT} were refused after the routine ran, and a {@code LONG RAW} came back as that text.
 */
class RawAsTextTest extends OracleIntegrationTest {

	private static final String READ = ", and a String would be read from it as hexadecimal, \"1A\" for one byte:"
			+ " declare a byte[], and read it as new String(bytes, StandardCharsets.UTF_8), or"
			+ " HexFormat.of().formatHex(bytes) for hexadecimal";

	private static final String SENT = ", and Oracle would read a String as hexadecimal, \"1A\" as one byte: send a"
			+ " byte[], as text.getBytes(StandardCharsets.UTF_8), or HexFormat.of().parseHex(text) for hexadecimal";

	public record Row(String bytes) {
	}

	public record Labeled(String label) {
	}

	public record Note(String bytes) {
	}

	@PlsqlPackage("RAT_PKG")
	interface RawReturn {
		@PlsqlRoutine("RAW_OF") String rawOf();
	}

	@PlsqlPackage("RAT_PKG")
	interface LongRawReturn {
		@PlsqlRoutine("LONG_RAW_OF") String longRawOf();
	}

	@PlsqlPackage("RAT_PKG")
	interface RawOut {
		@PlsqlRoutine("RAW_OUT") void rawOut(PlsqlOut<String> bytes);
	}

	@PlsqlPackage("RAT_PKG")
	interface LongRawOut {
		@PlsqlRoutine("LONG_RAW_OUT") void longRawOut(PlsqlOut<String> bytes);
	}

	@PlsqlPackage("RAT_PKG")
	interface RawInOut {
		@PlsqlRoutine("RAW_INOUT") void rawInOut(PlsqlOut<String> bytes);
	}

	@PlsqlPackage("RAT_PKG")
	interface LongRawIn {
		@PlsqlRoutine("LONG_RAW_LENGTH") Long longRawLength(String bytes);
	}

	@PlsqlPackage("RAT_PKG")
	interface RawCursor {
		@PlsqlRoutine("RAW_ROWS") List<Row> rawRows();
	}

	@PlsqlPackage("RAT_PKG")
	interface LongRawCursor {
		@PlsqlRoutine("LONG_RAW_ROWS") List<Row> longRawRows();
	}

	@PlsqlPackage("RAT_PKG")
	interface RawColumn {
		@PlsqlRoutine("RAW_ROWS") List<String> rawColumn();
	}

	@PlsqlPackage("RAT_PKG")
	interface RawElements {
		@PlsqlRoutine("RAW_LIST") List<String> rawList();
	}

	@PlsqlPackage("RAT_PKG")
	interface RawAttribute {
		@PlsqlRoutine("LABELED") Labeled labeled();
	}

	@PlsqlPackage("RAT_PKG")
	interface RawField {
		@PlsqlRoutine("NOTE_OF") Note noteOf();
	}

	@PlsqlPackage("RAT_PKG")
	interface Bytes {
		@PlsqlRoutine("RAW_OF") byte[] rawOf();
		@PlsqlRoutine("LONG_RAW_OF") byte[] longRawOf();
		@PlsqlRoutine("RAW_LIST") List<byte[]> rawList();
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE rat_labeled_t AS OBJECT (label RAW(16))",
				"CREATE OR REPLACE TYPE rat_raws_t AS TABLE OF RAW(16)",
				"CREATE OR REPLACE PACKAGE rat_pkg AS TYPE note IS RECORD (bytes RAW(16));"
						+ " FUNCTION raw_of RETURN RAW; FUNCTION long_raw_of RETURN LONG RAW;"
						+ " PROCEDURE raw_out(p_bytes OUT RAW); PROCEDURE long_raw_out(p_bytes OUT LONG RAW);"
						+ " PROCEDURE raw_inout(p_bytes IN OUT RAW); FUNCTION long_raw_length(p_bytes LONG RAW) RETURN NUMBER;"
						+ " FUNCTION raw_rows RETURN SYS_REFCURSOR; FUNCTION long_raw_rows RETURN SYS_REFCURSOR;"
						+ " FUNCTION raw_list RETURN rat_raws_t; FUNCTION labeled RETURN rat_labeled_t;"
						+ " FUNCTION note_of RETURN note; END;",
				"CREATE OR REPLACE PACKAGE BODY rat_pkg AS"
						+ " FUNCTION raw_of RETURN RAW IS BEGIN RETURN HEXTORAW('CAFE'); END;"
						+ " FUNCTION long_raw_of RETURN LONG RAW IS BEGIN RETURN HEXTORAW('CAFE'); END;"
						+ " PROCEDURE raw_out(p_bytes OUT RAW) IS BEGIN p_bytes := HEXTORAW('CAFE'); END;"
						+ " PROCEDURE long_raw_out(p_bytes OUT LONG RAW) IS BEGIN p_bytes := HEXTORAW('CAFE'); END;"
						+ " PROCEDURE raw_inout(p_bytes IN OUT RAW) IS BEGIN NULL; END;"
						+ " FUNCTION long_raw_length(p_bytes LONG RAW) RETURN NUMBER IS BEGIN"
						+ " RETURN UTL_RAW.LENGTH(p_bytes); END;"
						+ " FUNCTION raw_rows RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT HEXTORAW('CAFE') bytes FROM dual; RETURN c; END;"
						+ " FUNCTION long_raw_rows RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT bytes FROM rat_long_raw; RETURN c; END;"
						+ " FUNCTION raw_list RETURN rat_raws_t IS BEGIN RETURN rat_raws_t(HEXTORAW('CAFE')); END;"
						+ " FUNCTION labeled RETURN rat_labeled_t IS BEGIN RETURN rat_labeled_t(HEXTORAW('CAFE')); END;"
						+ " FUNCTION note_of RETURN note IS n note; BEGIN n.bytes := HEXTORAW('CAFE'); RETURN n; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE rat_pkg", "DROP TABLE rat_long_raw", "DROP TYPE rat_labeled_t", "DROP TYPE rat_raws_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			try {
				s.execute("CREATE TABLE rat_long_raw (bytes LONG RAW)");
				s.execute("INSERT INTO rat_long_raw VALUES (HEXTORAW('CAFE'))");
			} catch (SQLException e) {
				// created by an earlier statement list
			}
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	/** Refused on the first call and by validate, with the same message, the call never reaching the database. */
	private static void refused(Object proxy, Runnable call, String message) {
		assertThatThrownBy(call::run).isInstanceOf(PlsqlMappingException.class).hasMessageEndingWith(message);
		assertThatThrownBy(() -> PlsqlPackages.validate(proxy)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
	}

	@Test
	@DisplayName("a return value of a RAW and a LONG RAW into a String: refused before the call and by validate")
	void return_values() {
		RawReturn raw = pkg(RawReturn.class);
		refused(raw, raw::rawOf, "the return value of PENITENT_IT_CORE.RAT_PKG.RAW_OF is a RAW" + READ);
		LongRawReturn longRaw = pkg(LongRawReturn.class);
		refused(longRaw, longRaw::longRawOf, "the return value of PENITENT_IT_CORE.RAT_PKG.LONG_RAW_OF is a LONG RAW" + READ);
	}

	@Test
	@DisplayName("an OUT of a RAW and a LONG RAW into a String: refused before the call and by validate")
	void outs() {
		RawOut raw = pkg(RawOut.class);
		refused(raw, () -> raw.rawOut(new PlsqlOut<>()), "P_BYTES of PENITENT_IT_CORE.RAT_PKG.RAW_OUT is a RAW" + READ);
		LongRawOut longRaw = pkg(LongRawOut.class);
		refused(longRaw, () -> longRaw.longRawOut(new PlsqlOut<>()),
				"P_BYTES of PENITENT_IT_CORE.RAT_PKG.LONG_RAW_OUT is a LONG RAW" + READ);
	}

	@Test
	@DisplayName("an IN OUT and an IN, as refused already, the sending side's message")
	void in_out_and_in() {
		RawInOut raw = pkg(RawInOut.class);
		refused(raw, () -> raw.rawInOut(PlsqlOut.of("CAFE")), "P_BYTES of PENITENT_IT_CORE.RAT_PKG.RAW_INOUT is a RAW" + SENT);
		LongRawIn longRaw = pkg(LongRawIn.class);
		refused(longRaw, () -> longRaw.longRawLength("CAFE"),
				"P_BYTES of PENITENT_IT_CORE.RAT_PKG.LONG_RAW_LENGTH is a LONG RAW" + SENT);
	}

	@Test
	@DisplayName("a cursor's RAW and LONG RAW column into a String, in a record and alone: refused on the first call")
	void cursor_columns() {
		assertThatThrownBy(() -> pkg(RawCursor.class).rawRows()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW" + READ);
		assertThatThrownBy(() -> pkg(LongRawCursor.class).longRawRows()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a LONG RAW" + READ);
		assertThatThrownBy(() -> pkg(RawColumn.class).rawColumn()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW" + READ);
	}

	@Test
	@DisplayName("a collection's RAW element, an OBJECT's RAW attribute and a RECORD's RAW field into a String")
	void composites() {
		RawElements elements = pkg(RawElements.class);
		refused(elements, elements::rawList, "is a collection whose element is a RAW" + READ);
		RawAttribute attribute = pkg(RawAttribute.class);
		assertThatThrownBy(attribute::labeled).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW, and a String would be written as hexadecimal and read from it");
		RawField field = pkg(RawField.class);
		assertThatThrownBy(field::noteOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW, and a String would be written as hexadecimal and read from it");
		assertThatThrownBy(() -> PlsqlPackages.validate(field)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW, and a String would be written as hexadecimal and read from it");
		assertThatThrownBy(() -> PlsqlPackages.validate(attribute)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a RAW, and a String would be written as hexadecimal and read from it");
	}

	@Test
	@DisplayName("the same values as byte[]: the bytes of CAFE, on every path")
	void as_bytes() {
		Bytes bytes = pkg(Bytes.class);
		byte[] cafe = { (byte) 0xCA, (byte) 0xFE };
		assertThat(bytes.rawOf()).isEqualTo(cafe);
		assertThat(bytes.longRawOf()).isEqualTo(cafe);
		assertThat(bytes.rawList()).singleElement().isEqualTo(cafe);
	}
}
