package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A collection's element longer than its type declares (#458), as #431 does for attributes: refused before the call,
 * naming the element's position, the collection, its declaration and the value's length, the same on every character
 * set. Measured on 26ai and 12.2: the driver counted bytes, so that an element of {@code VARCHAR2(3 CHAR)} took up to
 * 12 in AL32UTF8, and {@code 'abcd'} reached the routine, its {@code LENGTH} 4; in WE8DEC, and for the other types
 * everywhere, it refused with {@code ORA-17072}, naming neither the collection nor the length, a {@code RAW} as
 * {@code OracleTypeRAW@...}.
 */
class ElementLengthTest extends OracleIntegrationTest {

	record Holder(List<String> names) {
	}

	@PlsqlPackage("ELEN_PKG")
	interface Sent {
		String vcIn(List<String> p);

		void vcInout(PlsqlOut<List<String>> p);

		String vbIn(List<String> p);

		String cIn(List<String> p);

		String nvIn(List<String> p);

		String rIn(List<byte[]> p);

		String pvcIn(List<String> p);

		String pnvIn(List<String> p);

		String prIn(List<byte[]> p);

		String objIn(Holder p);

		String nestedIn(List<List<String>> p);
	}

	private static final String LEN = "RETURN 'len=' || LENGTH(p(p.LAST));";

	private static final String RLEN = "RETURN 'bytes=' || UTL_RAW.LENGTH(p(p.LAST));";

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE elen_vc AS TABLE OF VARCHAR2(3 CHAR)", "CREATE TYPE elen_vb AS VARRAY(5) OF VARCHAR2(3 BYTE)",
				"CREATE TYPE elen_c AS TABLE OF CHAR(3 BYTE)", "CREATE TYPE elen_nv AS TABLE OF NVARCHAR2(3)",
				"CREATE TYPE elen_r AS TABLE OF RAW(3)", "CREATE TYPE elen_obj AS OBJECT (names elen_vc)",
				"CREATE TYPE elen_nested AS TABLE OF elen_vc",
				"CREATE PACKAGE elen_pkg AS TYPE pvc IS TABLE OF VARCHAR2(3 CHAR); TYPE pnv IS TABLE OF NVARCHAR2(3);"
						+ " TYPE pr IS TABLE OF RAW(3);"
						+ " FUNCTION vc_in(p elen_vc) RETURN VARCHAR2; PROCEDURE vc_inout(p IN OUT elen_vc);"
						+ " FUNCTION vb_in(p elen_vb) RETURN VARCHAR2;"
						+ " FUNCTION c_in(p elen_c) RETURN VARCHAR2; FUNCTION nv_in(p elen_nv) RETURN VARCHAR2;"
						+ " FUNCTION r_in(p elen_r) RETURN VARCHAR2; FUNCTION pvc_in(p pvc) RETURN VARCHAR2;"
						+ " FUNCTION pnv_in(p pnv) RETURN VARCHAR2; FUNCTION pr_in(p pr) RETURN VARCHAR2;"
						+ " FUNCTION obj_in(p elen_obj) RETURN VARCHAR2;"
						+ " FUNCTION nested_in(p elen_nested) RETURN VARCHAR2; END;",
				"CREATE PACKAGE BODY elen_pkg AS"
						+ " FUNCTION vc_in(p elen_vc) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " PROCEDURE vc_inout(p IN OUT elen_vc) IS BEGIN NULL; END;"
						+ " FUNCTION vb_in(p elen_vb) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " FUNCTION c_in(p elen_c) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " FUNCTION nv_in(p elen_nv) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " FUNCTION r_in(p elen_r) RETURN VARCHAR2 IS BEGIN " + RLEN + " END;"
						+ " FUNCTION pvc_in(p pvc) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " FUNCTION pnv_in(p pnv) RETURN VARCHAR2 IS BEGIN " + LEN + " END;"
						+ " FUNCTION pr_in(p pr) RETURN VARCHAR2 IS BEGIN " + RLEN + " END;"
						+ " FUNCTION obj_in(p elen_obj) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN 'len=' || LENGTH(p.names(p.names.LAST)); END;"
						+ " FUNCTION nested_in(p elen_nested) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN 'len=' || LENGTH(p(1)(1)); END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE elen_pkg", "DROP TYPE elen_nested FORCE", "DROP TYPE elen_obj FORCE",
				"DROP TYPE elen_vc FORCE", "DROP TYPE elen_vb FORCE", "DROP TYPE elen_c FORCE", "DROP TYPE elen_nv FORCE",
				"DROP TYPE elen_r FORCE");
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

	private static String outcome(Supplier<String> call) {
		try {
			return call.get();
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage();
		} catch (RuntimeException e) {
			return "! " + e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	private static final String EMOJI = "😀";

	private final Sent sent = PlsqlPackages.create(Sent.class, DATA_SOURCE);

	@Test
	@DisplayName("elements within their declared length are sent as they are, an accented one included")
	void fits() {
		assertThat(sent.vcIn(List.of("abc"))).isEqualTo("len=3");
		assertThat(sent.vcIn(List.of("ééé"))).isEqualTo("len=3");
		assertThat(sent.pvcIn(List.of("ab "))).isEqualTo("len=3");
		assertThat(sent.vbIn(List.of("abc"))).isEqualTo("len=3");
		assertThat(sent.cIn(List.of("abc"))).isEqualTo("len=3");
		assertThat(sent.nvIn(List.of("ééé"))).isEqualTo("len=3");
		assertThat(sent.pnvIn(List.of("abc"))).isEqualTo("len=3");
		assertThat(sent.rIn(List.<byte[]>of(new byte[3]))).isEqualTo("bytes=3");
		assertThat(sent.objIn(new Holder(List.of("abc")))).isEqualTo("len=3");
		assertThat(sent.nestedIn(List.of(List.of("abc")))).isEqualTo("len=3");
	}

	@Test
	@DisplayName("CHAR semantics: an element of more characters than declared, which AL32UTF8 let in, is refused")
	void char_semantics_longer() {
		assertThat(outcome(() -> sent.vcIn(List.of("abcd")))).isEqualTo("refused: vcIn(List): element 1 of PENITENT_IT_CORE.ELEN_VC"
				+ " is a VARCHAR2(3 CHAR), and the value has 4 characters, more than it holds: shorten it in Java, as the"
				+ " routine expects, or declare it longer");
		assertThat(outcome(() -> sent.pvcIn(List.of("éééé")))).startsWith("refused: pvcIn(List): element 1 of ")
				.contains("ELEN_PKG.PVC is a VARCHAR2(3 CHAR), and the value has 4 characters");
		assertThat(outcome(() -> sent.vcIn(List.of(EMOJI.repeat(4))))).startsWith("refused: ")
				.contains("is a VARCHAR2(3 CHAR), and the value has 4 characters");
		assertThat(outcome(() -> sent.vcIn(List.of("abc ")))).startsWith("refused: ")
				.contains("the value has 4 characters");
	}

	@Test
	@DisplayName("an element's refusal names its position, counted from 1")
	void position() {
		assertThat(outcome(() -> sent.vcIn(List.of("a", "b", "abcd")))).startsWith("refused: vcIn(List): element 3 of ");
	}

	@Test
	@DisplayName("CHAR semantics with emoji: three fit, counted as one character each, where the set holds them")
	void char_semantics_supplementary() {
		if (multibyte()) {
			assertThat(sent.vcIn(List.of(EMOJI.repeat(3)))).isEqualTo("len=3");
		} else {
			// in WE8DEC they arrived as three '¿', within the length: refused since #460, as the set has no emoji
			assertThat(outcome(() -> sent.vcIn(List.of(EMOJI.repeat(3))))).startsWith("refused: ")
					.contains("has no '" + EMOJI + "' (U+1F600)");
		}
	}

	@Test
	@DisplayName("BYTE semantics and CHAR(n BYTE): bytes in the database's character set, as the driver counted")
	void byte_semantics() {
		assertThat(outcome(() -> sent.vbIn(List.of("abcd")))).startsWith("refused: vbIn(List): element 1 of ")
				.contains("ELEN_VB is a VARCHAR2(3 BYTE), and the value has 4 bytes in the database's character set");
		assertThat(outcome(() -> sent.cIn(List.of("abcd")))).startsWith("refused: ")
				.contains("ELEN_C is a CHAR(3 BYTE), and the value has 4 bytes");
		if (multibyte()) {
			assertThat(outcome(() -> sent.vbIn(List.of("éé")))).startsWith("refused: ")
					.contains("the value has 4 bytes in the database's character set");
		} else {
			assertThat(sent.vbIn(List.of("ééé"))).isEqualTo("len=3");
		}
	}

	@Test
	@DisplayName("NVARCHAR2: characters of UTF-16, an emoji two")
	void national() {
		assertThat(outcome(() -> sent.nvIn(List.of("abcd")))).startsWith("refused: ")
				.contains("ELEN_NV is an NVARCHAR2(3), and the value has 4 characters, more than it holds");
		assertThat(outcome(() -> sent.pnvIn(List.of(EMOJI.repeat(2))))).startsWith("refused: ")
				.contains("is an NVARCHAR2(3), and the value has 4 characters, an emoji or another character beyond"
						+ " U+FFFF counting two");
	}

	@Test
	@DisplayName("RAW: bytes, named, where the driver said OracleTypeRAW@...")
	void raw() {
		assertThat(outcome(() -> sent.rIn(List.<byte[]>of(new byte[4])))).startsWith("refused: rIn(List): element 1 of ")
				.contains("ELEN_R is a RAW(3), and the value has 4 bytes, more than it holds");
		assertThat(outcome(() -> sent.prIn(List.<byte[]>of(new byte[12])))).startsWith("refused: ")
				.contains("ELEN_PKG.PR is a RAW(3), and the value has 12 bytes");
	}

	@Test
	@DisplayName("IN OUT: refused before the call, as IN")
	void inout() {
		assertThat(outcome(() -> {
			sent.vcInout(PlsqlOut.of(List.of("abcd")));
			return "sent";
		})).startsWith("refused: vcInout(PlsqlOut): element 1 of ").contains("ELEN_VC is a VARCHAR2(3 CHAR)");
	}

	@Test
	@DisplayName("a collection attribute of an OBJECT: its element, named with the attribute")
	void attribute() {
		assertThat(outcome(() -> sent.objIn(new Holder(List.of("ok", "abcd"))))).startsWith("refused: objIn(Holder): element 2 of ")
				.contains("NAMES of PENITENT_IT_CORE.ELEN_OBJ is a VARCHAR2(3 CHAR), and the value has 4 characters");
	}

	@Test
	@DisplayName("a collection of collections: the inner element, named with the inner collection")
	void nested() {
		assertThat(outcome(() -> sent.nestedIn(List.of(List.of("abcd"))))).startsWith("refused: nestedIn(List): element 1 of ")
				.contains("ELEN_VC is a VARCHAR2(3 CHAR), and the value has 4 characters");
	}
}
