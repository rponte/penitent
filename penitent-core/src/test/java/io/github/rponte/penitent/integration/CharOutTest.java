package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A {@code CHAR} or an {@code NCHAR} that comes out of a routine as an {@code OUT} or an {@code IN OUT} (#216). A formal
 * {@code CHAR} parameter has no length of its own: PL/SQL pads it with blanks to the bind's, 32,767 characters, as the
 * routine assigns it, so that {@code 'ab'} and {@code 'ab  '} are the same bytes before they leave it. Penitent takes
 * off those blanks, U+0020 only, and nothing else: a tab, a line break, a no-break space, a leading blank stay, and a
 * value longer than a {@code %TYPE}'s declared length comes back whole, never cut. A return value, a cursor's column,
 * an attribute, a field and an element keep what Oracle gives, padded to their declared length.
 */
class CharOutTest extends OracleIntegrationTest {

	public enum Uf { CE, SP }

	public record Coded(String code) {
	}

	@PlsqlPackage("CHO_PKG")
	interface Chars {
		@PlsqlRoutine("OUT_OF") void outOf(String value, PlsqlOut<String> text);
		@PlsqlRoutine("OUT_TYPED") void outTyped(String value, PlsqlOut<String> text);
		@PlsqlRoutine("OUT_BIG") void outBig(Long count, String tail, PlsqlOut<String> text);
		@PlsqlRoutine("INOUT_SAME") void inOutSame(PlsqlOut<String> text);
		@PlsqlRoutine("INOUT_UPPER") void inOutUpper(PlsqlOut<String> text);
		@PlsqlRoutine("NOUT_OF") void noutOf(String value, PlsqlOut<String> text);
		@PlsqlRoutine("NINOUT_SAME") void ninOutSame(PlsqlOut<String> text);
		@PlsqlRoutine("OUT_OF") void outAsCharacter(String value, PlsqlOut<Character> text);
		@PlsqlRoutine("OUT_OF") void outAsEnum(String value, PlsqlOut<Uf> text);
		@PlsqlRoutine("OUT_OF") void outAsFlag(String value,
				@PlsqlBoolean(trueValue = "S", falseValue = "N") PlsqlOut<Boolean> text);
		@PlsqlRoutine("RET_OF") String retOf(String value);
		@PlsqlRoutine("RET_TYPED") String retTyped(String value);
		@PlsqlRoutine("OBJ_OF") Coded objOf();
		@PlsqlRoutine("OBJ_OUT") void objOut(PlsqlOut<Coded> coded);
		@PlsqlRoutine("REC_OF") Coded recOf();
		@PlsqlRoutine("REC_OUT") void recOut(PlsqlOut<Coded> coded);
		@PlsqlRoutine("ROW_OF") Coded rowOf();
		@PlsqlRoutine("LIST_OF") List<String> listOf();
		@PlsqlRoutine("PLIST_OUT") void plistOut(PlsqlOut<List<String>> codes);
		@PlsqlRoutine("ROWS_OF") List<Coded> rowsOf();
	}

	interface Blocks {
		@PlsqlBlock("BEGIN cho_pkg.out_of('ab', :result); END;")
		String bindAsActual();

		@PlsqlBlock("DECLARE v CHAR(32767); BEGIN cho_pkg.out_of('ab', v); :result := RTRIM(v, ' '); END;")
		String trimmedInTheBlock();
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE TYPE cho_coded_t AS OBJECT (code CHAR(5))", "CREATE TYPE cho_list_t AS TABLE OF CHAR(5)",
				"CREATE TABLE cho_t (code CHAR(5))", "INSERT INTO cho_t VALUES ('ab')",
				"CREATE OR REPLACE PACKAGE cho_pkg AS TYPE rec IS RECORD (code CHAR(5));"
						+ " TYPE plist IS TABLE OF CHAR(5) INDEX BY PLS_INTEGER;"
						+ " PROCEDURE out_of(p_value VARCHAR2, p_text OUT CHAR);"
						+ " PROCEDURE out_typed(p_value VARCHAR2, p_text OUT cho_t.code%TYPE);"
						+ " PROCEDURE out_big(p_count NUMBER, p_tail VARCHAR2, p_text OUT CHAR);"
						+ " PROCEDURE inout_same(p_text IN OUT CHAR); PROCEDURE inout_upper(p_text IN OUT CHAR);"
						+ " PROCEDURE nout_of(p_value NVARCHAR2, p_text OUT NCHAR); PROCEDURE ninout_same(p_text IN OUT NCHAR);"
						+ " FUNCTION ret_of(p_value VARCHAR2) RETURN CHAR;"
						+ " FUNCTION ret_typed(p_value VARCHAR2) RETURN cho_t.code%TYPE;"
						+ " FUNCTION obj_of RETURN cho_coded_t; PROCEDURE obj_out(p OUT cho_coded_t);"
						+ " FUNCTION rec_of RETURN rec; PROCEDURE rec_out(p OUT rec); FUNCTION row_of RETURN cho_t%ROWTYPE;"
						+ " FUNCTION list_of RETURN cho_list_t; PROCEDURE plist_out(p OUT plist);"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR; END;",
				"CREATE OR REPLACE PACKAGE BODY cho_pkg AS"
						+ " PROCEDURE out_of(p_value VARCHAR2, p_text OUT CHAR) IS BEGIN p_text := p_value; END;"
						+ " PROCEDURE out_typed(p_value VARCHAR2, p_text OUT cho_t.code%TYPE) IS BEGIN p_text := p_value; END;"
						+ " PROCEDURE out_big(p_count NUMBER, p_tail VARCHAR2, p_text OUT CHAR) IS BEGIN"
						+ " p_text := RPAD('x', p_count, 'x') || p_tail; END;"
						+ " PROCEDURE inout_same(p_text IN OUT CHAR) IS BEGIN NULL; END;"
						+ " PROCEDURE inout_upper(p_text IN OUT CHAR) IS BEGIN p_text := UPPER(p_text); END;"
						+ " PROCEDURE nout_of(p_value NVARCHAR2, p_text OUT NCHAR) IS BEGIN p_text := p_value; END;"
						+ " PROCEDURE ninout_same(p_text IN OUT NCHAR) IS BEGIN NULL; END;"
						+ " FUNCTION ret_of(p_value VARCHAR2) RETURN CHAR IS BEGIN RETURN p_value; END;"
						+ " FUNCTION ret_typed(p_value VARCHAR2) RETURN cho_t.code%TYPE IS BEGIN RETURN p_value; END;"
						+ " FUNCTION obj_of RETURN cho_coded_t IS BEGIN RETURN cho_coded_t('ab'); END;"
						+ " PROCEDURE obj_out(p OUT cho_coded_t) IS BEGIN p := cho_coded_t('ab'); END;"
						+ " FUNCTION rec_of RETURN rec IS r rec; BEGIN r.code := 'ab'; RETURN r; END;"
						+ " PROCEDURE rec_out(p OUT rec) IS BEGIN p.code := 'ab'; END;"
						+ " FUNCTION row_of RETURN cho_t%ROWTYPE IS r cho_t%ROWTYPE; BEGIN SELECT * INTO r FROM cho_t;"
						+ " RETURN r; END;"
						+ " FUNCTION list_of RETURN cho_list_t IS BEGIN RETURN cho_list_t('ab'); END;"
						+ " PROCEDURE plist_out(p OUT plist) IS BEGIN p(1) := 'ab'; END;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT code FROM cho_t; RETURN c; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE cho_pkg", "DROP TABLE cho_t", "DROP TYPE cho_list_t", "DROP TYPE cho_coded_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private final Chars chars = pkg(Chars.class);

	private String out(String value) {
		PlsqlOut<String> text = new PlsqlOut<>();
		chars.outOf(value, text);
		return text.get();
	}

	@Test
	@DisplayName("an OUT CHAR: the blanks PL/SQL pads it with taken off, its own trailing blanks with them")
	void out_char_without_the_padding() {
		assertThat(out("ab")).isEqualTo("ab");
		assertThat(out("ab  ")).isEqualTo("ab");
		assertThat(out("  ab")).isEqualTo("  ab");
		assertThat(out("a b")).isEqualTo("a b");
		assertThat(out("ação")).isEqualTo("ação");
	}

	@Test
	@DisplayName("an OUT CHAR ending in a tab, a line break, a no-break space, where the character set holds one, or a"
			+ " NUL: kept, only U+0020 is padding")
	void out_char_keeps_other_characters() {
		assertThat(out("ab\t")).isEqualTo("ab\t");
		assertThat(out("ab\n")).isEqualTo("ab\n");
		assertThat(out("ab\r\n  ")).isEqualTo("ab\r\n");
		if (holdsNoBreakSpace()) {
			assertThat(out("ab ")).isEqualTo("ab ");
		}
		assertThat(out("ab\u0000")).isEqualTo("ab\u0000");
	}

	/**
	 * Whether the database's character set holds a no-break space: {@code WE8DEC}, as Oracle's 12.2 image has, turns
	 * it into a blank, {@code U+0020}, which a {@code CHAR} pads with (#341).
	 */
	private static boolean holdsNoBreakSpace() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet rs = s.executeQuery("select ascii(to_char(unistr('\\00A0'))) from dual")) {
			rs.next();
			return rs.getInt(1) != ' ';
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("an OUT CHAR of blanks only is an empty text, not null; NULL and '' are null")
	void out_char_blank_and_null() {
		assertThat(out("   ")).isEmpty();
		assertThat(out(" ")).isEmpty();
		assertThat(out(null)).isNull();
		assertThat(out("")).isNull();
	}

	@Test
	@DisplayName("never cut: a %TYPE of CHAR(5) given seven characters, and a value of 32,767 bytes, come back whole")
	void out_char_never_cut() {
		PlsqlOut<String> typed = new PlsqlOut<>();
		chars.outTyped("abcdefg", typed);
		assertThat(typed.get()).isEqualTo("abcdefg");
		chars.outTyped("ab", typed);
		assertThat(typed.get()).isEqualTo("ab");
		PlsqlOut<String> big = new PlsqlOut<>();
		chars.outBig(32_767L, null, big);
		assertThat(big.get()).isEqualTo("x".repeat(32_767));
		chars.outBig(32_765L, "  ", big);
		assertThat(big.get()).isEqualTo("x".repeat(32_765));
	}

	@Test
	@DisplayName("an IN OUT CHAR: unchanged, changed, sent with blanks of its own, and null")
	void in_out_char() {
		PlsqlOut<String> same = PlsqlOut.of("ab");
		chars.inOutSame(same);
		assertThat(same.get()).isEqualTo("ab");
		PlsqlOut<String> sentWithBlanks = PlsqlOut.of("ab  ");
		chars.inOutSame(sentWithBlanks);
		assertThat(sentWithBlanks.get()).isEqualTo("ab");
		PlsqlOut<String> upper = PlsqlOut.of("ab");
		chars.inOutUpper(upper);
		assertThat(upper.get()).isEqualTo("AB");
		PlsqlOut<String> nothing = PlsqlOut.of(null);
		chars.inOutSame(nothing);
		assertThat(nothing.get()).isNull();
		// at 32,767 bytes the output is registered as a CLOB (#215): the blanks come off all the same
		PlsqlOut<String> atLimit = PlsqlOut.of("x".repeat(32_765) + "  ");
		chars.inOutSame(atLimit);
		assertThat(atLimit.get()).isEqualTo("x".repeat(32_765));
	}

	@Test
	@DisplayName("an OUT and an IN OUT NCHAR, one-byte and multibyte characters")
	void nchar() {
		PlsqlOut<String> text = new PlsqlOut<>();
		chars.noutOf("ab", text);
		assertThat(text.get()).isEqualTo("ab");
		chars.noutOf("中文 ", text);
		assertThat(text.get()).isEqualTo("中文");
		PlsqlOut<String> same = PlsqlOut.of("ab");
		chars.ninOutSame(same);
		assertThat(same.get()).isEqualTo("ab");
	}

	@Test
	@DisplayName("an OUT CHAR read as a Character, an enum and a @PlsqlBoolean flag")
	void out_char_converted() {
		PlsqlOut<Character> character = new PlsqlOut<>();
		chars.outAsCharacter("x", character);
		assertThat(character.get()).isEqualTo('x');
		PlsqlOut<Uf> uf = new PlsqlOut<>();
		chars.outAsEnum("CE", uf);
		assertThat(uf.get()).isEqualTo(Uf.CE);
		PlsqlOut<Boolean> flag = new PlsqlOut<>();
		chars.outAsFlag("S", flag);
		assertThat(flag.get()).isTrue();
	}

	@Test
	@DisplayName("a return value keeps what the routine returns: its own blanks, and more than a %TYPE's length")
	void return_value_untouched() {
		assertThat(chars.retOf("ab")).isEqualTo("ab");
		assertThat(chars.retOf("ab  ")).isEqualTo("ab  ");
		assertThat(chars.retTyped("abcdefg")).isEqualTo("abcdefg");
	}

	@Test
	@DisplayName("a CHAR(5) of an OBJECT, a RECORD, a %ROWTYPE, a collection and a cursor: padded to 5, as Oracle holds it")
	void declared_lengths_untouched() {
		assertThat(chars.objOf().code()).isEqualTo("ab   ");
		PlsqlOut<Coded> object = new PlsqlOut<>();
		chars.objOut(object);
		assertThat(object.get().code()).isEqualTo("ab   ");
		assertThat(chars.recOf().code()).isEqualTo("ab   ");
		PlsqlOut<Coded> record = new PlsqlOut<>();
		chars.recOut(record);
		assertThat(record.get().code()).isEqualTo("ab   ");
		assertThat(chars.rowOf().code()).isEqualTo("ab   ");
		assertThat(chars.listOf()).containsExactly("ab   ");
		PlsqlOut<List<String>> indexBy = new PlsqlOut<>();
		chars.plistOut(indexBy);
		assertThat(indexBy.get()).containsExactly("ab   ");
		assertThat(chars.rowsOf()).extracting(Coded::code).containsExactly("ab   ");
	}

	@Test
	@DisplayName("a block's bind as a CHAR OUT's actual: padded, since a block declares no type; RTRIM in the block")
	void a_block() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.bindAsActual()).hasSize(32_767).startsWith("ab ");
		assertThat(blocks.trimmedInTheBlock()).isEqualTo("ab");
	}

	@Test
	@DisplayName("validate passes")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(chars)).doesNotThrowAnyException();
	}
}
