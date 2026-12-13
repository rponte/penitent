package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text or bytes longer than an attribute, a field or a column declares, sent in an OBJECT, a package's RECORD or a
 * table's {@code %ROWTYPE} (#431): refused before the call, naming it, its declared length and the value's, the same
 * on every character set. The driver checked bytes only: a {@code VARCHAR2(10 CHAR)} took up to 40 in AL32UTF8, so
 * that 18 characters reached the routine, held by an attribute of 10, and in WE8DEC, 10, which it refused with
 * {@code ORA-17072}, naming nothing.
 */
class DeclaredLengthTest extends OracleIntegrationTest {

	record Lengths(String vc, String vb, String c, String nv, byte[] r) {
	}

	enum Destination {
		PAY, INVALID_TO_RECEIVE
	}

	/** The same attributes, the first as an enum, which becomes its name() only as it is encoded. */
	record EnumLengths(Destination vc, String vb, String c, String nv, byte[] r) {
	}

	@PlsqlPackage("DLEN_PKG")
	interface Sent {
		String objIn(Lengths p);

		void objInout(PlsqlOut<Lengths> p);

		String recIn(Lengths p);

		void recInout(PlsqlOut<Lengths> p);

		String rowIn(Lengths p);

		void rowInout(PlsqlOut<Lengths> p);

		String listIn(java.util.List<String> p);

		@io.github.rponte.penitent.PlsqlRoutine("obj_in")
		String objInEnum(EnumLengths p);

		@io.github.rponte.penitent.PlsqlRoutine("rec_in")
		String recInEnum(EnumLengths p);
	}

	private static final String COLUMNS = "(vc VARCHAR2(10 CHAR), vb VARCHAR2(10 BYTE), c CHAR(5 BYTE),"
			+ " nv NVARCHAR2(5), r RAW(4))";

	private static final String LENGTHS = "RETURN 'vc=' || LENGTH(p.vc) || ',vb=' || LENGTHB(p.vb) || ',c=' || LENGTH(p.c)"
			+ " || ',nv=' || LENGTH(p.nv) || ',r=' || UTL_RAW.LENGTH(p.r);";

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE dlen_obj AS OBJECT " + COLUMNS, "CREATE TYPE dlen_list AS TABLE OF VARCHAR2(3 BYTE)",
				"CREATE TABLE dlen_tab " + COLUMNS,
				"CREATE PACKAGE dlen_pkg AS TYPE rec IS RECORD " + COLUMNS + ";"
						+ " FUNCTION obj_in(p dlen_obj) RETURN VARCHAR2; PROCEDURE obj_inout(p IN OUT dlen_obj);"
						+ " FUNCTION rec_in(p rec) RETURN VARCHAR2; PROCEDURE rec_inout(p IN OUT rec);"
						+ " FUNCTION row_in(p dlen_tab%ROWTYPE) RETURN VARCHAR2;"
						+ " PROCEDURE row_inout(p IN OUT dlen_tab%ROWTYPE);"
						+ " FUNCTION list_in(p dlen_list) RETURN VARCHAR2; END;",
				"CREATE PACKAGE BODY dlen_pkg AS"
						+ " FUNCTION obj_in(p dlen_obj) RETURN VARCHAR2 IS BEGIN " + LENGTHS + " END;"
						+ " PROCEDURE obj_inout(p IN OUT dlen_obj) IS BEGIN NULL; END;"
						+ " FUNCTION rec_in(p rec) RETURN VARCHAR2 IS BEGIN " + LENGTHS + " END;"
						+ " PROCEDURE rec_inout(p IN OUT rec) IS BEGIN NULL; END;"
						+ " FUNCTION row_in(p dlen_tab%ROWTYPE) RETURN VARCHAR2 IS BEGIN " + LENGTHS + " END;"
						+ " PROCEDURE row_inout(p IN OUT dlen_tab%ROWTYPE) IS BEGIN NULL; END;"
						+ " FUNCTION list_in(p dlen_list) RETURN VARCHAR2 IS BEGIN RETURN p(1); END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE dlen_pkg", "DROP TABLE dlen_tab PURGE", "DROP TYPE dlen_obj FORCE",
				"DROP TYPE dlen_list FORCE");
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

	/** Whether the database's character set takes more than a byte for an 'é', as AL32UTF8 does and WE8DEC not. */
	private static boolean multibyte() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet rs = s.executeQuery("SELECT LENGTHB('é') FROM DUAL")) {
			rs.next();
			return rs.getInt(1) > 1;
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private final Sent sent = PlsqlPackages.create(Sent.class, DATA_SOURCE);

	private static Lengths vc(String vc) {
		return new Lengths(vc, "b", "c", "n", new byte[] { 1 });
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

	private String inout(java.util.function.Consumer<PlsqlOut<Lengths>> call, Lengths value) {
		return outcome(() -> {
			PlsqlOut<Lengths> out = PlsqlOut.of(value);
			call.accept(out);
			return "vc=" + out.get().vc().length();
		});
	}

	// --- what fits, sent as it is --------------------------------------------------------------------------------

	@Test
	@DisplayName("a text of the declared length, in characters or in bytes, sent as it is")
	void fits() {
		assertThat(sent.objIn(new Lengths("é".repeat(10), "b".repeat(10), "c".repeat(5), "ñ".repeat(5),
				new byte[4]))).isEqualTo("vc=10,vb=10,c=5,nv=5,r=4");
		assertThat(sent.recIn(vc("é".repeat(10)))).startsWith("vc=10,");
		assertThat(sent.rowIn(vc("é".repeat(10)))).startsWith("vc=10,");
		assertThat(inout(sent::objInout, vc("é".repeat(10)))).isEqualTo("vc=10");
	}

	// --- longer than declared: refused before the call, the same on every character set ---------------------------

	@Test
	@DisplayName("a VARCHAR2(10 CHAR) sent 18 characters: refused in an OBJECT, a RECORD and a %ROWTYPE, IN and IN OUT")
	void char_semantics_longer() {
		String refused = "is a VARCHAR2(10 CHAR), and the value has 18 characters, more than it holds";
		assertThat(outcome(() -> sent.objIn(vc("x".repeat(18)))))
				.startsWith("refused: ").contains("VC of PENITENT_IT_CORE.DLEN_OBJ " + refused);
		assertThat(outcome(() -> sent.recIn(vc("x".repeat(18))))).startsWith("refused: ").contains("VC of ")
				.contains(refused);
		assertThat(outcome(() -> sent.rowIn(vc("x".repeat(18))))).startsWith("refused: ").contains("VC of ")
				.contains(refused);
		assertThat(inout(sent::objInout, vc("x".repeat(18)))).startsWith("refused: ").contains(refused);
		assertThat(inout(sent::recInout, vc("x".repeat(18)))).startsWith("refused: ").contains(refused);
		assertThat(inout(sent::rowInout, vc("x".repeat(18)))).startsWith("refused: ").contains(refused);
	}

	@Test
	@DisplayName("a VARCHAR2(10 CHAR) sent 11 accented characters: refused, though they fit 40 bytes")
	void char_semantics_accented() {
		assertThat(outcome(() -> sent.objIn(vc("é".repeat(11)))))
				.startsWith("refused: ").contains("is a VARCHAR2(10 CHAR), and the value has 11 characters");
	}

	@Test
	@DisplayName("a VARCHAR2(10 BYTE) sent 11 bytes: refused, naming the bytes, not the driver's ORA-17072")
	void byte_semantics_longer() {
		String refused = "is a VARCHAR2(10 BYTE), and the value has 11 bytes in the database's character set";
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b".repeat(11), "c", "n", null))))
				.startsWith("refused: ").contains("VB of PENITENT_IT_CORE.DLEN_OBJ " + refused);
		assertThat(outcome(() -> sent.recIn(new Lengths("a", "b".repeat(11), "c", "n", null))))
				.startsWith("refused: ").contains(refused);
		assertThat(outcome(() -> sent.rowIn(new Lengths("a", "b".repeat(11), "c", "n", null))))
				.startsWith("refused: ").contains(refused);
	}

	@Test
	@DisplayName("a VARCHAR2(10 BYTE) sent 6 accented characters: 12 bytes in AL32UTF8, refused; 6 in WE8DEC, sent")
	void byte_semantics_by_character_set() {
		Lengths six = new Lengths("a", "é".repeat(6), "c", "n", null);
		if (multibyte()) {
			assertThat(outcome(() -> sent.objIn(six))).startsWith("refused: ")
					.contains("is a VARCHAR2(10 BYTE), and the value has 12 bytes in the database's character set");
		} else {
			assertThat(sent.objIn(six)).contains(",vb=6,");
		}
	}

	@Test
	@DisplayName("a CHAR(5), an NVARCHAR2(5) and a RAW(4) sent longer: refused, naming each")
	void char_nvarchar2_raw_longer() {
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b", "c".repeat(7), "n", null)))).startsWith("refused: ")
				.contains("C of PENITENT_IT_CORE.DLEN_OBJ is a CHAR(5 BYTE), and the value has 7 bytes");
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b", "c", "n".repeat(7), null)))).startsWith("refused: ")
				.contains("NV of PENITENT_IT_CORE.DLEN_OBJ is an NVARCHAR2(5), and the value has 7 characters");
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b", "c", "n", new byte[6])))).startsWith("refused: ")
				.contains("R of PENITENT_IT_CORE.DLEN_OBJ is a RAW(4), and the value has 6 bytes");
	}

	// --- counted as Oracle counts: an emoji, blanks at the end -----------------------------------------------------

	private static final String EMOJI = "\uD83D\uDE00";

	@Test
	@DisplayName("a VARCHAR2(10 CHAR) counts an emoji as one character, as LENGTH does in AL32UTF8: 10 sent, 11 refused")
	void char_semantics_supplementary() {
		if (multibyte()) {
			assertThat(sent.objIn(vc(EMOJI.repeat(10)))).startsWith("vc=10,");
			assertThat(sent.recIn(vc(EMOJI.repeat(10)))).startsWith("vc=10,");
		}
		assertThat(outcome(() -> sent.objIn(vc(EMOJI.repeat(11))))).startsWith("refused: ")
				.contains("is a VARCHAR2(10 CHAR), and the value has 11 characters");
	}

	@Test
	@DisplayName("an NVARCHAR2(5) counts an emoji as two characters, as LENGTH does in AL16UTF16: 2 sent, 3 refused")
	void national_supplementary() {
		assertThat(sent.objIn(new Lengths("a", "b", "c", EMOJI.repeat(2), null))).contains(",nv=4,");
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b", "c", EMOJI.repeat(3), null)))).startsWith("refused: ")
				.contains("is an NVARCHAR2(5), and the value has 6 characters, an emoji or another character beyond"
						+ " U+FFFF counting two");
		assertThat(outcome(() -> sent.recIn(new Lengths("a", "b", "c", EMOJI.repeat(3), null)))).startsWith("refused: ")
				.contains("NV of PENITENT_IT_CORE.DLEN_PKG.REC is an NVARCHAR2(5)");
	}

	@Test
	@DisplayName("blanks at the end count, as the driver counts them: a CHAR(5) of 5 sent, of 7 refused")
	void trailing_blanks() {
		assertThat(sent.objIn(new Lengths("a", "b", "c    ", "n", null))).contains(",c=5,");
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "b", "ab     ", "n", null)))).startsWith("refused: ")
				.contains("is a CHAR(5 BYTE), and the value has 7 bytes");
		assertThat(outcome(() -> sent.objIn(new Lengths("a", "ab          ", "c", "n", null)))).startsWith("refused: ")
				.contains("is a VARCHAR2(10 BYTE), and the value has 12 bytes");
	}

	@Test
	@DisplayName("the message: the declared type, the value's length, and the way out")
	void message() {
		assertThat(outcome(() -> sent.objIn(vc("x".repeat(18))))).isEqualTo("refused: objIn(Lengths): VC of"
				+ " PENITENT_IT_CORE.DLEN_OBJ is a VARCHAR2(10 CHAR), and the value has 18 characters, more than it"
				+ " holds: shorten it in Java, as the routine expects, or declare it longer");
	}

	@Test
	@DisplayName("a collection's element longer than declared, which Penitent does not check yet: the driver's ORA-17072, explained")
	void element_left_to_the_driver() {
		assertThat(sent.listIn(java.util.List.of("abc"))).isEqualTo("abc");
		// the code, not the text: drivers 19 and 21 leave "ORA-17072" out of the message, 23 writes it
		assertThatThrownBy(() -> sent.listIn(java.util.List.of("abcdef"))).isInstanceOf(PlsqlExecutionException.class)
				.satisfies(e -> assertThat(((PlsqlExecutionException) e).getCode()).isEqualTo(17072))
				.hasMessageContaining("The driver refused a value longer than the type it goes to declares,"
						+ " counted in bytes in the database's character set: most likely an element of a collection");
	}

	@Test
	@DisplayName("an enum, sent as its name(), longer than declared: refused as a String is, checked once it is the text sent")
	void enum_longer() {
		assertThat(sent.objInEnum(new EnumLengths(Destination.PAY, "b", "c", "n", null))).startsWith("vc=3,");
		assertThat(outcome(() -> sent.objInEnum(new EnumLengths(Destination.INVALID_TO_RECEIVE, "b", "c", "n", null))))
				.startsWith("refused: ").contains("is a VARCHAR2(10 CHAR), and the value has 18 characters");
		assertThat(outcome(() -> sent.recInEnum(new EnumLengths(Destination.INVALID_TO_RECEIVE, "b", "c", "n", null))))
				.startsWith("refused: ").contains("is a VARCHAR2(10 CHAR), and the value has 18 characters");
	}
}
