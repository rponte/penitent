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

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A literal of {@code @PlsqlBoolean} with blanks around it, or of blanks only (#554): refused by {@code validate} and
 * before the first call, on every point, rather than passing {@code validate} and failing on the call, or never
 * reading back. A {@code CHAR} needs no blank: Oracle pads it on writing, and the value read loses the pad. A flag
 * stored as blanks, as {@code 'X'}/{@code ' '} in a {@code CHAR(1)}, takes a converter.
 */
class BooleanLiteralBlanksTest extends OracleIntegrationTest {

	private static final String AROUND = "has blanks around it: declare it without them";
	private static final String ONLY = "is blanks only";

	public record Flag(@PlsqlBoolean(trueValue = " 1 ", falseValue = "0") Boolean flag) {
	}

	public record Row(@PlsqlBoolean(trueValue = "S ", falseValue = "N") Boolean flag) {
	}

	@PlsqlPackage("BLL_PKG")
	interface NumberParameter {
		@PlsqlRoutine("ECHO_NUM") Long echo(@PlsqlBoolean(trueValue = " 1 ", falseValue = " 0 ") Boolean flag);
	}

	@PlsqlPackage("BLL_PKG")
	interface TextReturn {
		@PlsqlRoutine("ECHO_TEXT") @PlsqlBoolean(trueValue = "TRUE ", falseValue = "FALSE") Boolean echo(String flag);
	}

	@PlsqlPackage("BLL_PKG")
	interface BlanksOnly {
		@PlsqlRoutine("ECHO_TEXT") String echo(@PlsqlBoolean(trueValue = "X", falseValue = " ") Boolean flag);
	}

	@PlsqlPackage("BLL_PKG")
	interface Attribute {
		@PlsqlRoutine("OBJ_ECHO") Flag echo(Flag flag);
	}

	@PlsqlPackage("BLL_PKG")
	interface Element {
		@PlsqlRoutine("TEXTS_OF") @PlsqlBoolean(trueValue = " S", falseValue = "N") List<Boolean> texts();
	}

	@PlsqlPackage("BLL_PKG")
	interface Column {
		@PlsqlRoutine("ROWS_OF") List<Row> rows();
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :flag; end;")
		String bind(@PlsqlBoolean(trueValue = "S ", falseValue = "N") Boolean flag);
	}

	interface BlockResult {
		@PlsqlBlock("begin :result := 'S'; end;")
		@PlsqlBoolean(trueValue = "S", falseValue = " ")
		Boolean result();
	}

	/** A flag stored as {@code 'X'} or a blank, in a {@code CHAR(1)}: what a literal of blanks cannot say. */
	public static class MarkConverter implements PlsqlConverter<Boolean, String> {
		@Override
		public String toDatabase(Boolean value) {
			return value ? "X" : " ";
		}

		@Override
		public Boolean fromDatabase(String value) {
			if ("X".equals(value)) {
				return true;
			}
			if (" ".equals(value)) {
				return false;
			}
			throw new IllegalArgumentException("not a mark: '" + value + "'");
		}
	}

	@PlsqlPackage("BLL_PKG")
	interface Marks {
		@PlsqlRoutine("MARK_OF") @PlsqlConvert(MarkConverter.class) Boolean markOf(String v);

		@PlsqlRoutine("SHOWN") String shown(@PlsqlConvert(MarkConverter.class) Boolean mark);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE bll_obj_t AS OBJECT (flag NUMBER)",
				"CREATE OR REPLACE TYPE bll_texts_t AS TABLE OF VARCHAR2(5)",
				"CREATE OR REPLACE PACKAGE bll_pkg AS FUNCTION echo_num(flag NUMBER) RETURN NUMBER;"
						+ " FUNCTION echo_text(flag VARCHAR2) RETURN VARCHAR2;"
						+ " FUNCTION obj_echo(o bll_obj_t) RETURN bll_obj_t; FUNCTION texts_of RETURN bll_texts_t;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR; FUNCTION mark_of(v VARCHAR2) RETURN CHAR;"
						+ " FUNCTION shown(mark CHAR) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY bll_pkg AS"
						+ " FUNCTION echo_num(flag NUMBER) RETURN NUMBER IS BEGIN RETURN flag; END;"
						+ " FUNCTION echo_text(flag VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN flag; END;"
						+ " FUNCTION obj_echo(o bll_obj_t) RETURN bll_obj_t IS BEGIN RETURN o; END;"
						+ " FUNCTION texts_of RETURN bll_texts_t IS BEGIN RETURN bll_texts_t('S', 'N'); END;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN OPEN c FOR"
						+ " SELECT 'S' flag FROM dual; RETURN c; END;"
						+ " FUNCTION mark_of(v VARCHAR2) RETURN CHAR IS c CHAR(1) := v; BEGIN RETURN c; END;"
						+ " FUNCTION shown(mark CHAR) RETURN VARCHAR2 IS BEGIN RETURN '[' || mark || ']'; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bll_pkg", "DROP TYPE bll_obj_t", "DROP TYPE bll_texts_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("blanks around a number's literal: refused by validate and before the call, which failed on sending")
	void around_a_number() {
		NumberParameter wrong = pkg(NumberParameter.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAG of PENITENT_IT_CORE.BLL_PKG.ECHO_NUM: the literal ' 1 ' of @PlsqlBoolean "
						+ AROUND);
		assertThatThrownBy(() -> wrong.echo(true)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal ' 1 ' of @PlsqlBoolean " + AROUND);
	}

	@Test
	@DisplayName("blanks around a text's literal, as for a CHAR: refused, which never read back")
	void around_a_text() {
		TextReturn wrong = pkg(TextReturn.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of PENITENT_IT_CORE.BLL_PKG.ECHO_TEXT: the literal 'TRUE ' of"
						+ " @PlsqlBoolean " + AROUND + ", as 'TRUE': Oracle pads a CHAR, and a value read is compared"
						+ " without its blanks");
		assertThatThrownBy(() -> wrong.echo("TRUE")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal 'TRUE ' of @PlsqlBoolean " + AROUND);
	}

	@Test
	@DisplayName("a literal of blanks only: refused, which was taken as no literal and written as N")
	void blanks_only() {
		BlanksOnly wrong = pkg(BlanksOnly.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAG of PENITENT_IT_CORE.BLL_PKG.ECHO_TEXT: the literal ' ' of @PlsqlBoolean "
						+ ONLY + ": \"\" keeps the type's own literals, and a flag stored as blanks takes a converter,"
						+ " with @PlsqlConvert");
		assertThatThrownBy(() -> wrong.echo(false)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal ' ' of @PlsqlBoolean " + ONLY);
	}

	@Test
	@DisplayName("an attribute's, an element's and a cursor column's literal: refused alike")
	void other_points() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Attribute.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal ' 1 ' of @PlsqlBoolean " + AROUND);
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Element.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal ' S' of @PlsqlBoolean " + AROUND);
		// a cursor's columns are known as it opens
		assertThatThrownBy(() -> pkg(Column.class).rows()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal 'S ' of @PlsqlBoolean " + AROUND);
	}

	@Test
	@DisplayName("a block's bind and :result: refused by validate and before the call")
	void blocks() {
		Blocks blocks = pkg(Blocks.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(blocks)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter flag: the literal 'S ' of @PlsqlBoolean " + AROUND);
		assertThatThrownBy(() -> blocks.bind(true)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal 'S ' of @PlsqlBoolean " + AROUND);
		assertThatThrownBy(() -> pkg(BlockResult.class).result()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result: the literal ' ' of @PlsqlBoolean " + ONLY);
	}

	@Test
	@DisplayName("a flag stored as 'X' or a blank in a CHAR(1): a converter writes and reads it, both ways")
	void blanks_through_a_converter() {
		Marks marks = pkg(Marks.class);
		assertThat(marks.markOf("X")).isTrue();
		assertThat(marks.markOf(" ")).isFalse();
		assertThat(marks.shown(true)).isEqualTo("[X]");
		assertThat(marks.shown(false)).isEqualTo("[ ]");
		PlsqlPackages.validate(marks);
	}
}
