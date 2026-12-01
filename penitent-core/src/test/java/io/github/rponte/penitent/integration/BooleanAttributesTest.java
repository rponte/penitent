package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * Flags as an OBJECT's attributes and a RECORD's fields, in each type a composite holds, without
 * {@code @PlsqlBoolean} (#197): a number's {@code 1} and {@code 0}, a text's {@code Y} and {@code N}, a
 * {@code BOOLEAN}; read, {@code NULL} included, and sent.
 */
class BooleanAttributesTest extends OracleIntegrationTest {

	public record ObjectFlags(Boolean anInteger, Boolean aFloat, Boolean aNumber, Boolean aChar, Boolean anNvarchar2,
			Boolean aClob) {
	}

	public record RecordFlags(Boolean aPlsInteger, Boolean aBinaryInteger, Boolean anInteger, Boolean aVarchar2,
			Boolean aBoolean) {
	}

	@PlsqlPackage("BAT_PKG")
	interface Flags {
		@PlsqlRoutine("OBJ_OF") ObjectFlags objectOf(Long which);
		@PlsqlRoutine("OBJ_SENT") String objectSent(ObjectFlags flags);
		@PlsqlRoutine("REC_OF") RecordFlags recordOf(Long which);
		@PlsqlRoutine("REC_SENT") String recordSent(RecordFlags flags);
	}

	private final Flags flags = pkg(Flags.class);

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE bat_obj_t AS OBJECT (an_integer INTEGER, a_float FLOAT, a_number NUMBER(1),"
				+ " a_char CHAR(1), an_nvarchar2 NVARCHAR2(1), a_clob CLOB)",
				"CREATE OR REPLACE PACKAGE bat_pkg AS TYPE rec IS RECORD (a_pls_integer PLS_INTEGER,"
						+ " a_binary_integer BINARY_INTEGER, an_integer INTEGER, a_varchar2 VARCHAR2(1), a_boolean BOOLEAN);"
						+ " FUNCTION obj_of(which NUMBER) RETURN bat_obj_t; FUNCTION obj_sent(o bat_obj_t) RETURN VARCHAR2;"
						+ " FUNCTION rec_of(which NUMBER) RETURN rec; FUNCTION rec_sent(r rec) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY bat_pkg AS"
						+ " FUNCTION n(x NUMBER) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(x), 'NULL'); END;"
						+ " FUNCTION t(x VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN NVL(x, 'NULL'); END;"
						+ " FUNCTION obj_of(which NUMBER) RETURN bat_obj_t IS BEGIN RETURN CASE which"
						+ " WHEN 1 THEN bat_obj_t(1, 1, 1, 'Y', N'y', 'Y') WHEN 0 THEN bat_obj_t(0, 0, 0, 'N', N'N', 'n')"
						+ " ELSE bat_obj_t(NULL, NULL, NULL, NULL, NULL, NULL) END; END;"
						+ " FUNCTION obj_sent(o bat_obj_t) RETURN VARCHAR2 IS BEGIN RETURN n(o.an_integer) || ',' || n(o.a_float)"
						+ " || ',' || n(o.a_number) || ',' || t(o.a_char) || ',' || t(o.an_nvarchar2) || ',' || t(o.a_clob); END;"
						+ " FUNCTION rec_of(which NUMBER) RETURN rec IS r rec; BEGIN IF which = 1 THEN r.a_pls_integer := 1;"
						+ " r.a_binary_integer := 1; r.an_integer := 1; r.a_varchar2 := 'Y'; r.a_boolean := TRUE;"
						+ " ELSIF which = 0 THEN r.a_pls_integer := 0; r.a_binary_integer := 0; r.an_integer := 0;"
						+ " r.a_varchar2 := 'N'; r.a_boolean := FALSE; END IF; RETURN r; END;"
						+ " FUNCTION rec_sent(r rec) RETURN VARCHAR2 IS BEGIN RETURN n(r.a_pls_integer) || ',' || n(r.a_binary_integer)"
						+ " || ',' || n(r.an_integer) || ',' || t(r.a_varchar2) || ',' || CASE WHEN r.a_boolean THEN 'TRUE'"
						+ " WHEN NOT r.a_boolean THEN 'FALSE' ELSE 'NULL' END; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bat_pkg", "DROP TYPE bat_obj_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("an OBJECT's INTEGER, FLOAT, NUMBER, CHAR, NVARCHAR2 and CLOB flags, read")
	void object_read() {
		assertThat(flags.objectOf(1L)).isEqualTo(new ObjectFlags(true, true, true, true, true, true));
		assertThat(flags.objectOf(0L)).isEqualTo(new ObjectFlags(false, false, false, false, false, false));
		assertThat(flags.objectOf(null)).isEqualTo(new ObjectFlags(null, null, null, null, null, null));
	}

	@Test
	@DisplayName("an OBJECT's flags, sent")
	void object_sent() {
		assertThat(flags.objectSent(new ObjectFlags(true, true, true, true, true, true))).isEqualTo("1,1,1,Y,Y,Y");
		assertThat(flags.objectSent(new ObjectFlags(false, false, false, false, false, false))).isEqualTo("0,0,0,N,N,N");
		assertThat(flags.objectSent(new ObjectFlags(null, null, null, null, null, null)))
				.isEqualTo("NULL,NULL,NULL,NULL,NULL,NULL");
	}

	@Test
	@DisplayName("a RECORD's PLS_INTEGER, BINARY_INTEGER, INTEGER, VARCHAR2 and BOOLEAN flags, read and sent")
	void record_both_ways() {
		assertThat(flags.recordOf(1L)).isEqualTo(new RecordFlags(true, true, true, true, true));
		assertThat(flags.recordOf(0L)).isEqualTo(new RecordFlags(false, false, false, false, false));
		assertThat(flags.recordOf(null)).isEqualTo(new RecordFlags(null, null, null, null, null));
		assertThat(flags.recordSent(new RecordFlags(true, true, true, true, true))).isEqualTo("1,1,1,Y,TRUE");
		assertThat(flags.recordSent(new RecordFlags(false, false, false, false, false))).isEqualTo("0,0,0,N,FALSE");
		assertThat(flags.recordSent(new RecordFlags(null, null, null, null, null))).isEqualTo("NULL,NULL,NULL,NULL,NULL");
	}
}
