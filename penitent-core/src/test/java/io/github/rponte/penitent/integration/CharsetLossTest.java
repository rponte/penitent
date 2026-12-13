package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text with a character the database's character set cannot hold (#460), as an emoji, a '€' or a Chinese one in
 * WE8DEC: refused before the call, naming the point, the character and the set, with a way out. Measured on 12.2 in
 * WE8DEC: each such character reached the routine as '¿', silently, at every point a text goes in the database's
 * character set: a parameter {@code IN} and {@code IN OUT}, a {@code CHAR}, a {@code CLOB}, an attribute, a field, a
 * column of a {@code %ROWTYPE}, a collection's element and a block's bind. An {@code NVARCHAR2}, an {@code NCHAR} and
 * an {@code NCLOB}, in the national character set, held it. In AL32UTF8, every character arrives as sent.
 */
class CharsetLossTest extends OracleIntegrationTest {

	record Obj(String vc, String nv) {
	}

	record Holder(List<String> names) {
	}

	@PlsqlPackage("CS460_PKG")
	interface Pkg {
		String vcIn(String p);

		void vcInout(PlsqlOut<String> p);

		String chIn(String p);

		String clobIn(String p);

		String nvIn(String p);

		String nclobIn(String p);

		String objIn(Obj p);

		String objNvIn(Obj p);

		String recIn(Obj p);

		String rowIn(Obj p);

		String listIn(List<String> p);

		String holderIn(Holder p);
	}

	interface Block {
		@PlsqlBlock("begin :result := ASCIISTR(:p) || '|' || LENGTH(:p); end;")
		String echo(String p);
	}

	private static final String SHOW = "RETURN ASCIISTR(x) || '|' || LENGTH(x);";

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE cs460_obj AS OBJECT (vc VARCHAR2(40 CHAR), nv NVARCHAR2(40))",
				"CREATE TABLE cs460_tab (vc VARCHAR2(40 CHAR), nv NVARCHAR2(40))",
				"CREATE TYPE cs460_list AS TABLE OF VARCHAR2(40 CHAR)",
				"CREATE TYPE cs460_holder AS OBJECT (names cs460_list)",
				"CREATE PACKAGE cs460_pkg AS TYPE rec IS RECORD (vc VARCHAR2(40 CHAR), nv NVARCHAR2(40));"
						+ " FUNCTION vc_in(p VARCHAR2) RETURN VARCHAR2; PROCEDURE vc_inout(p IN OUT VARCHAR2);"
						+ " FUNCTION ch_in(p CHAR) RETURN VARCHAR2; FUNCTION clob_in(p CLOB) RETURN VARCHAR2;"
						+ " FUNCTION nv_in(p NVARCHAR2) RETURN VARCHAR2; FUNCTION nclob_in(p NCLOB) RETURN VARCHAR2;"
						+ " FUNCTION obj_in(p cs460_obj) RETURN VARCHAR2; FUNCTION obj_nv_in(p cs460_obj) RETURN VARCHAR2;"
						+ " FUNCTION rec_in(p rec) RETURN VARCHAR2; FUNCTION row_in(p cs460_tab%ROWTYPE) RETURN VARCHAR2;"
						+ " FUNCTION list_in(p cs460_list) RETURN VARCHAR2;"
						+ " FUNCTION holder_in(p cs460_holder) RETURN VARCHAR2; END;",
				"CREATE PACKAGE BODY cs460_pkg AS"
						+ " FUNCTION vc_in(p VARCHAR2) RETURN VARCHAR2 IS x VARCHAR2(200) := p; BEGIN " + SHOW + " END;"
						+ " PROCEDURE vc_inout(p IN OUT VARCHAR2) IS BEGIN p := ASCIISTR(p) || '|' || LENGTH(p); END;"
						+ " FUNCTION ch_in(p CHAR) RETURN VARCHAR2 IS x VARCHAR2(200) := p; BEGIN " + SHOW + " END;"
						+ " FUNCTION clob_in(p CLOB) RETURN VARCHAR2 IS x VARCHAR2(200) := DBMS_LOB.SUBSTR(p, 100);"
						+ " BEGIN " + SHOW + " END;"
						+ " FUNCTION nv_in(p NVARCHAR2) RETURN VARCHAR2 IS x NVARCHAR2(200) := p; BEGIN " + SHOW + " END;"
						+ " FUNCTION nclob_in(p NCLOB) RETURN VARCHAR2 IS x NVARCHAR2(200) := DBMS_LOB.SUBSTR(p, 100);"
						+ " BEGIN " + SHOW + " END;"
						+ " FUNCTION obj_in(p cs460_obj) RETURN VARCHAR2 IS x VARCHAR2(200) := p.vc; BEGIN " + SHOW
						+ " END;"
						+ " FUNCTION obj_nv_in(p cs460_obj) RETURN VARCHAR2 IS x NVARCHAR2(200) := p.nv; BEGIN " + SHOW
						+ " END;"
						+ " FUNCTION rec_in(p rec) RETURN VARCHAR2 IS x VARCHAR2(200) := p.vc; BEGIN " + SHOW + " END;"
						+ " FUNCTION row_in(p cs460_tab%ROWTYPE) RETURN VARCHAR2 IS x VARCHAR2(200) := p.vc; BEGIN "
						+ SHOW + " END;"
						+ " FUNCTION list_in(p cs460_list) RETURN VARCHAR2 IS x VARCHAR2(200) := p(p.LAST); BEGIN " + SHOW
						+ " END;"
						+ " FUNCTION holder_in(p cs460_holder) RETURN VARCHAR2 IS x VARCHAR2(200) := p.names(p.names.LAST);"
						+ " BEGIN " + SHOW + " END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE cs460_pkg", "DROP TABLE cs460_tab PURGE", "DROP TYPE cs460_holder FORCE",
				"DROP TYPE cs460_list FORCE", "DROP TYPE cs460_obj FORCE");
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				try {
					s.execute(sql);
				} catch (SQLException e) {
					if (!sql.startsWith("DROP")) {
						throw new IllegalStateException(sql, e);
					}
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The database's character set, as WE8DEC or AL32UTF8. */
	private static String charset() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT value FROM nls_database_parameters"
						+ " WHERE parameter = 'NLS_CHARACTERSET'")) {
			rs.next();
			return rs.getString(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean unicode() {
		return charset().startsWith("AL32UTF8") || charset().equals("UTF8");
	}

	private static String outcome(Supplier<String> call) {
		try {
			return call.get();
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage();
		} catch (RuntimeException e) {
			return "! " + e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	private static final String EURO = "€";

	private static final String EMOJI = "😀";

	private static final String CJK = "日本";

	private final Pkg pkg = pkg(Pkg.class);

	private final Block block = pkg(Block.class);

	/** {@code sent}, as {@code ASCIISTR} shows it, arrived whole; or, where the set cannot hold it, was refused. */
	private void arrivesOrRefused(Supplier<String> call, String arrived, String... refusal) {
		if (unicode()) {
			assertThat(call.get()).isEqualTo(arrived);
		} else {
			String result = outcome(call);
			assertThat(result).startsWith("refused: ");
			for (String part : refusal) {
				assertThat(result).contains(part);
			}
		}
	}

	@Test
	@DisplayName("a text the database's character set holds arrives as sent, accented letters included")
	void held() {
		assertThat(pkg.vcIn("ação")).isEqualTo("a\\00E7\\00E3o|4");
		assertThat(pkg.objIn(new Obj("ação", "x"))).isEqualTo("a\\00E7\\00E3o|4");
		assertThat(block.echo("ação")).isEqualTo("a\\00E7\\00E3o|4");
		assertThat(pkg.listIn(List.of("ação"))).isEqualTo("a\\00E7\\00E3o|4");
	}

	@Test
	@DisplayName("a parameter: refused, naming it, the character, the set and what Oracle would put instead")
	void parameter() {
		if (unicode()) {
			assertThat(pkg.vcIn("a" + EURO)).isEqualTo("a\\20AC|2");
		} else {
			assertThat(outcome(() -> pkg.vcIn("a" + EURO))).isEqualTo("refused: vcIn(String): P of"
					+ " PENITENT_IT_CORE.CS460_PKG.VC_IN is a VARCHAR2, and the database's character set, " + charset()
					+ ", has no '€' (U+20AC): Oracle would put '¿' in its place, silently. Send it to an"
					+ " NVARCHAR2, an NCHAR or an NCLOB, which the national character set holds, or leave it out in"
					+ " Java");
		}
	}

	@Test
	@DisplayName("IN OUT, CHAR and CLOB parameters: refused as a VARCHAR2 is")
	void other_parameters() {
		arrivesOrRefused(() -> {
			PlsqlOut<String> out = PlsqlOut.of(CJK);
			pkg.vcInout(out);
			return out.get();
		}, "\\65E5\\672C|2", "P of PENITENT_IT_CORE.CS460_PKG.VC_INOUT is a VARCHAR2", "has no '日' (U+65E5)");
		arrivesOrRefused(() -> pkg.chIn(EMOJI), "\\D83D\\DE00|1", "is a CHAR", "has no '" + EMOJI + "' (U+1F600)");
		arrivesOrRefused(() -> pkg.clobIn(EURO), "\\20AC|1", "P of PENITENT_IT_CORE.CS460_PKG.CLOB_IN is a CLOB",
				"has no '€'");
	}

	@Test
	@DisplayName("an attribute, a field and a %ROWTYPE's column: refused, named as #431 names them")
	void composites() {
		arrivesOrRefused(() -> pkg.objIn(new Obj(EURO, "x")), "\\20AC|1",
				"VC of PENITENT_IT_CORE.CS460_OBJ is a VARCHAR2(40 CHAR), and the database's character set");
		arrivesOrRefused(() -> pkg.recIn(new Obj(EMOJI, "x")), "\\D83D\\DE00|1", "VC of ", "REC is a VARCHAR2(40 CHAR)");
		arrivesOrRefused(() -> pkg.rowIn(new Obj(CJK, "x")), "\\65E5\\672C|2", "VC of ", "CS460_TAB");
	}

	@Test
	@DisplayName("a collection's element, a parameter's or an attribute's: refused, named by its position")
	void elements() {
		arrivesOrRefused(() -> pkg.listIn(List.of("a", EURO)), "\\20AC|1",
				"element 2 of PENITENT_IT_CORE.CS460_LIST is a VARCHAR2(40 CHAR)", "has no '€'");
		arrivesOrRefused(() -> pkg.holderIn(new Holder(List.of(EMOJI))), "\\D83D\\DE00|1",
				"element 1 of NAMES of PENITENT_IT_CORE.CS460_HOLDER", "(U+1F600)");
	}

	@Test
	@DisplayName("a block's bind, which goes in the database's character set: refused, naming the parameter")
	void block_bind() {
		arrivesOrRefused(() -> block.echo(EURO), "\\20AC|1", "parameter p goes in the database's character set, ",
				"has no '€'");
	}

	@Test
	@DisplayName("NVARCHAR2, NCLOB and an NVARCHAR2 attribute, in the national character set: whole, everywhere")
	void national() {
		assertThat(pkg.nvIn(EURO + EMOJI + CJK)).isEqualTo("\\20AC\\D83D\\DE00\\65E5\\672C|5");
		assertThat(pkg.nclobIn(EURO + EMOJI)).isEqualTo("\\20AC\\D83D\\DE00|3");
		assertThat(pkg.objNvIn(new Obj("x", EURO + EMOJI))).isEqualTo("\\20AC\\D83D\\DE00|3");
	}
}
