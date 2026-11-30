package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text or bytes sent to a routine's parameter, up to what PL/SQL holds (#215): 32,767 bytes for a {@code VARCHAR2},
 * a {@code CHAR}, a {@code LONG}, a {@code RAW} and a {@code LONG RAW}, counted in the database's character set; and
 * for an {@code NVARCHAR2}, in the national one, 16,383 characters in {@code AL16UTF16}. Up to the limit, an
 * {@code IN} and an {@code IN OUT} work, the latter one byte further than it did: from 32,767 bytes the driver sends
 * the value as a LOB, which the output must be registered as, where it failed with {@code ORA-17012}. Above the limit,
 * refused before the call, naming the parameter, the size and the way out, where it failed with {@code ORA-06502} as
 * if the routine had raised it, or {@code ORA-17012}.
 */
class PlsqlSizeLimitTest extends OracleIntegrationTest {

	private static final int LIMIT = 32_767;

	@PlsqlPackage("PSL_PKG")
	interface Sizes {
		@PlsqlRoutine("TEXT_BYTES") Long textBytes(String text);
		@PlsqlRoutine("TEXT_INOUT") void textInOut(PlsqlOut<String> text);
		@PlsqlRoutine("CHAR_BYTES") Long charBytes(String text);
		@PlsqlRoutine("LONG_BYTES") Long longBytes(String text);
		@PlsqlRoutine("LONG_INOUT") void longInOut(PlsqlOut<String> text);
		@PlsqlRoutine("RAW_BYTES") Long rawBytes(byte[] bytes);
		@PlsqlRoutine("RAW_INOUT") void rawInOut(PlsqlOut<byte[]> bytes);
		@PlsqlRoutine("LONG_RAW_BYTES") Long longRawBytes(byte[] bytes);
		@PlsqlRoutine("LONG_RAW_INOUT") void longRawInOut(PlsqlOut<byte[]> bytes);
		@PlsqlRoutine("NTEXT_LENGTH") Long ntextLength(String text);
		@PlsqlRoutine("NTEXT_INOUT") void ntextInOut(PlsqlOut<String> text);
		@PlsqlRoutine("TWO_INOUT") void twoInOut(PlsqlOut<String> large, PlsqlOut<String> small);
		@PlsqlRoutine("NTEXT_OF") String ntextOf(String character, Long count);
		@PlsqlRoutine("NTEXT_OUT") void ntextOut(String character, Long count, PlsqlOut<String> text);
	}

	interface Blocks {
		@PlsqlBlock("DECLARE c CLOB := :text; BEGIN :result := DBMS_LOB.GETLENGTH(c); END;")
		Long clobLength(String text);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE PACKAGE psl_pkg AS"
				+ " FUNCTION text_bytes(p_text VARCHAR2) RETURN NUMBER; PROCEDURE text_inout(p_text IN OUT VARCHAR2);"
				+ " FUNCTION char_bytes(p_text CHAR) RETURN NUMBER;"
				+ " FUNCTION long_bytes(p_text LONG) RETURN NUMBER; PROCEDURE long_inout(p_text IN OUT LONG);"
				+ " FUNCTION raw_bytes(p_bytes RAW) RETURN NUMBER; PROCEDURE raw_inout(p_bytes IN OUT RAW);"
				+ " FUNCTION long_raw_bytes(p_bytes LONG RAW) RETURN NUMBER;"
				+ " PROCEDURE long_raw_inout(p_bytes IN OUT LONG RAW);"
				+ " FUNCTION ntext_length(p_text NVARCHAR2) RETURN NUMBER;"
				+ " PROCEDURE ntext_inout(p_text IN OUT NVARCHAR2);"
				+ " PROCEDURE two_inout(p_large IN OUT VARCHAR2, p_small IN OUT VARCHAR2);"
				+ " FUNCTION ntext_of(p_character NVARCHAR2, p_count NUMBER) RETURN NVARCHAR2;"
				+ " PROCEDURE ntext_out(p_character NVARCHAR2, p_count NUMBER, p_text OUT NVARCHAR2); END;",
				"CREATE OR REPLACE PACKAGE BODY psl_pkg AS"
						+ " FUNCTION text_bytes(p_text VARCHAR2) RETURN NUMBER IS BEGIN RETURN LENGTHB(p_text); END;"
						+ " PROCEDURE text_inout(p_text IN OUT VARCHAR2) IS BEGIN p_text := UPPER(p_text); END;"
						+ " FUNCTION char_bytes(p_text CHAR) RETURN NUMBER IS BEGIN RETURN LENGTHB(p_text); END;"
						+ " FUNCTION long_bytes(p_text LONG) RETURN NUMBER IS BEGIN RETURN LENGTHB(p_text); END;"
						+ " PROCEDURE long_inout(p_text IN OUT LONG) IS BEGIN p_text := UPPER(p_text); END;"
						+ " FUNCTION raw_bytes(p_bytes RAW) RETURN NUMBER IS BEGIN RETURN UTL_RAW.LENGTH(p_bytes); END;"
						+ " PROCEDURE raw_inout(p_bytes IN OUT RAW) IS BEGIN"
						+ " p_bytes := UTL_RAW.BIT_COMPLEMENT(p_bytes); END;"
						+ " FUNCTION long_raw_bytes(p_bytes LONG RAW) RETURN NUMBER IS BEGIN"
						+ " RETURN UTL_RAW.LENGTH(p_bytes); END;"
						+ " PROCEDURE long_raw_inout(p_bytes IN OUT LONG RAW) IS BEGIN"
						+ " p_bytes := UTL_RAW.BIT_COMPLEMENT(p_bytes); END;"
						+ " FUNCTION ntext_length(p_text NVARCHAR2) RETURN NUMBER IS BEGIN RETURN LENGTH(p_text); END;"
						+ " PROCEDURE ntext_inout(p_text IN OUT NVARCHAR2) IS BEGIN p_text := UPPER(p_text); END;"
						+ " PROCEDURE two_inout(p_large IN OUT VARCHAR2, p_small IN OUT VARCHAR2) IS BEGIN"
						+ " p_large := UPPER(p_large); p_small := UPPER(p_small); END;"
						// RPAD counts a wide character as two columns: the text is built one character at a time
						+ " FUNCTION ntext_of(p_character NVARCHAR2, p_count NUMBER) RETURN NVARCHAR2 IS"
						+ " r NVARCHAR2(32767); BEGIN FOR i IN 1 .. p_count LOOP r := r || p_character; END LOOP;"
						+ " RETURN r; END;"
						+ " PROCEDURE ntext_out(p_character NVARCHAR2, p_count NUMBER, p_text OUT NVARCHAR2) IS BEGIN"
						+ " p_text := ntext_of(p_character, p_count); END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE psl_pkg");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private final Sizes sizes = pkg(Sizes.class);

	/** {@code bytes} bytes in AL32UTF8: two-byte 'ã's, and an 'a' for an odd count. */
	private static String multibyte(int bytes) {
		return "ã".repeat(bytes / 2) + (bytes % 2 == 1 ? "a" : "");
	}

	private static byte[] bytes(int length) {
		byte[] bytes = new byte[length];
		for (int i = 0; i < length; i++) {
			bytes[i] = (byte) i;
		}
		return bytes;
	}

	private static byte[] complement(byte[] bytes) {
		byte[] complement = bytes.clone();
		for (int i = 0; i < complement.length; i++) {
			complement[i] = (byte) ~complement[i];
		}
		return complement;
	}

	@Test
	@DisplayName("a VARCHAR2, a CHAR and a LONG IN: up to 32,767 bytes, one-byte and two-byte characters")
	void texts_in_up_to_the_limit() {
		for (String text : new String[] { "a".repeat(LIMIT), multibyte(LIMIT), multibyte(LIMIT - 1) }) {
			int bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
			assertThat(sizes.textBytes(text)).isEqualTo(bytes);
			assertThat(sizes.charBytes(text)).isEqualTo(bytes);
			assertThat(sizes.longBytes(text)).isEqualTo(bytes);
		}
	}

	@Test
	@DisplayName("a VARCHAR2 and a LONG IN OUT: up to 32,767 bytes, past the 32,766 where the driver sends a CLOB")
	void texts_in_out_up_to_the_limit() {
		for (String text : new String[] { "a".repeat(LIMIT - 1), "a".repeat(LIMIT), multibyte(LIMIT), "short" }) {
			PlsqlOut<String> varchar = PlsqlOut.of(text);
			sizes.textInOut(varchar);
			assertThat(varchar.get()).isEqualTo(text.toUpperCase(java.util.Locale.ROOT));
			PlsqlOut<String> longText = PlsqlOut.of(text);
			sizes.longInOut(longText);
			assertThat(longText.get()).isEqualTo(text.toUpperCase(java.util.Locale.ROOT));
		}
	}

	@Test
	@DisplayName("two IN OUT texts in one call, one at the limit and one short: each registered as its size asks")
	void two_texts_in_out() {
		PlsqlOut<String> large = PlsqlOut.of("a".repeat(LIMIT));
		PlsqlOut<String> small = PlsqlOut.of("b");
		sizes.twoInOut(large, small);
		assertThat(large.get()).isEqualTo("A".repeat(LIMIT));
		assertThat(small.get()).isEqualTo("B");
	}

	@Test
	@DisplayName("a text above 32,767 bytes, IN and IN OUT: refused before the call, naming the size and a CLOB")
	void texts_above_the_limit() {
		String message = "P_TEXT of PLSQL_TEST.PSL_PKG.TEXT_BYTES is a VARCHAR2, which PL/SQL holds up to 32,767 bytes"
				+ " in the database's character set, and the value is 32,768: declare the parameter a CLOB";
		assertThatThrownBy(() -> sizes.textBytes("a".repeat(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
		assertThatThrownBy(() -> sizes.textBytes(multibyte(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
		assertThatThrownBy(() -> sizes.textBytes("a".repeat(40_000))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("is a VARCHAR2, which PL/SQL holds up to 32,767 bytes in the database's"
						+ " character set, and the value is 40,000: declare the parameter a CLOB");
		assertThatThrownBy(() -> sizes.charBytes("a".repeat(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("is a CHAR, which PL/SQL holds up to 32,767 bytes in the database's character"
						+ " set, and the value is 32,768: declare the parameter a CLOB");
		assertThatThrownBy(() -> sizes.longBytes("a".repeat(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("is a LONG, which PL/SQL holds up to 32,767 bytes in the database's character"
						+ " set, and the value is 32,768: declare the parameter a CLOB");
		assertThatThrownBy(() -> sizes.textInOut(PlsqlOut.of("a".repeat(LIMIT + 1))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("P_TEXT of PLSQL_TEST.PSL_PKG.TEXT_INOUT is a VARCHAR2, which PL/SQL holds up to"
						+ " 32,767 bytes in the database's character set, and the value is 32,768: declare the"
						+ " parameter a CLOB");
	}

	@Test
	@DisplayName("a RAW and a LONG RAW, IN and IN OUT: up to 32,767 bytes, the IN OUT past 32,766")
	void bytes_up_to_the_limit() {
		for (int length : new int[] { 1, LIMIT - 1, LIMIT }) {
			byte[] sent = bytes(length);
			assertThat(sizes.rawBytes(sent)).isEqualTo(length);
			assertThat(sizes.longRawBytes(sent)).isEqualTo(length);
			PlsqlOut<byte[]> raw = PlsqlOut.of(sent.clone());
			sizes.rawInOut(raw);
			assertThat(raw.get()).isEqualTo(complement(sent));
			PlsqlOut<byte[]> longRaw = PlsqlOut.of(sent.clone());
			sizes.longRawInOut(longRaw);
			assertThat(longRaw.get()).isEqualTo(complement(sent));
		}
	}

	@Test
	@DisplayName("bytes above 32,767, IN and IN OUT: refused before the call, naming the size and a BLOB")
	void bytes_above_the_limit() {
		assertThatThrownBy(() -> sizes.rawBytes(bytes(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("P_BYTES of PLSQL_TEST.PSL_PKG.RAW_BYTES is a RAW, which PL/SQL holds up to"
						+ " 32,767 bytes, and the value is 32,768: declare the parameter a BLOB");
		assertThatThrownBy(() -> sizes.longRawBytes(bytes(LIMIT + 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("is a LONG RAW, which PL/SQL holds up to 32,767 bytes, and the value is 32,768:"
						+ " declare the parameter a BLOB");
		assertThatThrownBy(() -> sizes.rawInOut(PlsqlOut.of(bytes(LIMIT + 1))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("is a RAW, which PL/SQL holds up to 32,767 bytes, and the value is 32,768:"
						+ " declare the parameter a BLOB");
	}

	@Test
	@DisplayName("an NVARCHAR2: up to 16,383 characters of any width in AL16UTF16, both ways; above, refused naming an"
			+ " NCLOB")
	void national_text() {
		String atLimit = "ã".repeat(16_383);
		assertThat(sizes.ntextLength(atLimit)).isEqualTo(16_383);
		PlsqlOut<String> inOut = PlsqlOut.of("a".repeat(16_383));
		sizes.ntextInOut(inOut);
		assertThat(inOut.get()).isEqualTo("A".repeat(16_383));
		// three bytes each in AL32UTF8, 49,149 bytes, and two in AL16UTF16: sent in the national character set, where it
		// failed above 10,922 characters, sent in the database's
		String wide = "中".repeat(16_383);
		assertThat(sizes.ntextOf("中", 16_383L)).isEqualTo(wide);
		PlsqlOut<String> wideOut = new PlsqlOut<>();
		sizes.ntextOut("中", 16_383L, wideOut);
		assertThat(wideOut.get()).isEqualTo(wide);
		String mixed = "中".repeat(10_922) + "a";
		PlsqlOut<String> mixedInOut = PlsqlOut.of(mixed);
		sizes.ntextInOut(mixedInOut);
		assertThat(mixedInOut.get()).isEqualTo(mixed.toUpperCase(java.util.Locale.ROOT));
		PlsqlOut<String> wideInOut = PlsqlOut.of(wide);
		sizes.ntextInOut(wideInOut);
		assertThat(wideInOut.get()).isEqualTo(wide);
		assertThat(sizes.ntextLength(wide)).isEqualTo(16_383);
		assertThatThrownBy(() -> sizes.ntextLength("a".repeat(16_384))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("P_TEXT of PLSQL_TEST.PSL_PKG.NTEXT_LENGTH is an NVARCHAR2, which PL/SQL holds up"
						+ " to 32,767 bytes in the national character set, and the value is 32,768: declare the"
						+ " parameter an NCLOB");
		assertThatThrownBy(() -> sizes.ntextInOut(PlsqlOut.of("a".repeat(16_384))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is an NVARCHAR2, which PL/SQL holds");
	}

	@Test
	@DisplayName("null, an empty text and empty bytes: as before")
	void null_and_empty() {
		assertThat(sizes.textBytes(null)).isNull();
		assertThat(sizes.textBytes("")).isNull();
		PlsqlOut<String> nothing = PlsqlOut.of(null);
		sizes.textInOut(nothing);
		assertThat(nothing.get()).isNull();
		assertThat(sizes.rawBytes(new byte[0])).isNull();
	}

	@Test
	@DisplayName("a block's bind is not a routine's parameter: 40,000 characters into a CLOB variable, not refused")
	void a_block_is_not_limited() {
		assertThat(PlsqlPackages.create(Blocks.class, DATA_SOURCE).clobLength("a".repeat(40_000))).isEqualTo(40_000);
	}

	@Test
	@DisplayName("validate passes: the limit is the value's, not the declaration's")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(sizes)).doesNotThrowAnyException();
	}
}
