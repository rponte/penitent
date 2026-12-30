package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code @PlsqlBoolean(nullAs = ...)} on every path a flag takes (#197): a {@code NULL} flag read as {@code false} or
 * {@code true}, as an older schema means it, into a {@code Boolean} and a primitive {@code boolean}. Without it,
 * {@code NULL} is {@code null}, and an error into a primitive. It changes reading only: {@code null} is still sent as
 * {@code NULL}, {@code false} as the false literal.
 */
class BooleanNullAsTest extends OracleIntegrationTest {

	public record Flags(@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE) boolean active,
			@PlsqlBoolean(nullAs = NullAs.TRUE) Boolean vip) {
	}

	/** The same flags without nullAs: NULL into a primitive is refused. */
	public record StrictFlags(@PlsqlBoolean(trueValue = "S", falseValue = "N") boolean active, Boolean vip) {
	}

	public static class FlagsBean {
		@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		private boolean active;
		@PlsqlBoolean(nullAs = NullAs.TRUE)
		private Boolean vip;

		public boolean isActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}

		public Boolean getVip() {
			return vip;
		}

		public void setVip(Boolean vip) {
			this.vip = vip;
		}
	}

	@PlsqlPackage("BNA_PKG")
	interface Flagged {
		@PlsqlRoutine("FLAG_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		boolean flagOf(String v);

		@PlsqlRoutine("FLAG_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.TRUE)
		Boolean flagOrTrue(String v);

		@PlsqlRoutine("FLAG_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N")
		boolean strictFlagOf(String v);

		@PlsqlRoutine("FLAG_OUT")
		void flagOut(String v, @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE) PlsqlOut<Boolean> flag);

		@PlsqlRoutine("FLAG_INOUT")
		void flagInOut(@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE) PlsqlOut<Boolean> flag);

		@PlsqlRoutine("FLAG_SENT")
		String flagSent(@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE) Boolean flag);

		@PlsqlRoutine("FLAGS_OF") Flags flagsOf(String active, Long vip);
		@PlsqlRoutine("FLAGS_OF") StrictFlags strictFlagsOf(String active, Long vip);
		@PlsqlRoutine("FLAGS_OF") FlagsBean beanOf(String active, Long vip);
		@PlsqlRoutine("REC_OF") Flags recordOf(String active, Long vip);
		@PlsqlRoutine("ROWS_OF") List<Flags> rowsOf();

		@PlsqlRoutine("FLAG_LIST") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		List<Boolean> flagList();

		@PlsqlRoutine("BOOL_OF") @PlsqlBoolean(nullAs = NullAs.FALSE)
		Boolean boolOf(String v);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := bna_pkg.flag_of(:v); end;")
		@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		Boolean result(String v);

		/** nullAs alone declares no literals: the value stays PL/SQL's BOOLEAN, as a routine's does (#553). */
		@PlsqlBlock("begin :result := bna_pkg.bool_of(:v); end;")
		@PlsqlBoolean(nullAs = NullAs.FALSE)
		Boolean nativeResult(String v);

		@PlsqlBlock("declare f boolean := :flag; begin :result := case when f then 'yes' when not f then 'no' else 'null' end;"
				+ " end;")
		String nativeBind(@PlsqlBoolean(nullAs = NullAs.FALSE) Boolean flag);
	}

	private final Flagged flagged = pkg(Flagged.class);

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE bna_flags_t AS OBJECT (active CHAR(1), vip NUMBER(1))",
				"CREATE OR REPLACE TYPE bna_flag_list_t AS TABLE OF VARCHAR2(1)",
				"CREATE OR REPLACE PACKAGE bna_pkg AS TYPE rec IS RECORD (active VARCHAR2(1), vip NUMBER(1));"
						+ " FUNCTION flag_of(v VARCHAR2) RETURN VARCHAR2; PROCEDURE flag_out(v VARCHAR2, p OUT VARCHAR2);"
						+ " PROCEDURE flag_inout(p IN OUT VARCHAR2); FUNCTION flag_sent(p VARCHAR2) RETURN VARCHAR2;"
						+ " FUNCTION flags_of(a VARCHAR2, v NUMBER) RETURN bna_flags_t;"
						+ " FUNCTION rec_of(a VARCHAR2, v NUMBER) RETURN rec; FUNCTION rows_of RETURN SYS_REFCURSOR;"
						+ " FUNCTION flag_list RETURN bna_flag_list_t; FUNCTION bool_of(v VARCHAR2) RETURN BOOLEAN; END;",
				"CREATE OR REPLACE PACKAGE BODY bna_pkg AS"
						+ " FUNCTION flag_of(v VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN v; END;"
						+ " PROCEDURE flag_out(v VARCHAR2, p OUT VARCHAR2) IS BEGIN p := v; END;"
						+ " PROCEDURE flag_inout(p IN OUT VARCHAR2) IS BEGIN NULL; END;"
						+ " FUNCTION flag_sent(p VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN NVL(p, 'NULL'); END;"
						+ " FUNCTION flags_of(a VARCHAR2, v NUMBER) RETURN bna_flags_t IS BEGIN RETURN bna_flags_t(a, v); END;"
						+ " FUNCTION rec_of(a VARCHAR2, v NUMBER) RETURN rec IS r rec; BEGIN r.active := a; r.vip := v;"
						+ " RETURN r; END;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN OPEN c FOR"
						+ " SELECT CAST(NULL AS VARCHAR2(1)) active, CAST(NULL AS NUMBER(1)) vip FROM dual"
						+ " UNION ALL SELECT 'S', 0 FROM dual; RETURN c; END;"
						+ " FUNCTION flag_list RETURN bna_flag_list_t IS BEGIN RETURN bna_flag_list_t('S', NULL, 'N'); END;"
						+ " FUNCTION bool_of(v VARCHAR2) RETURN BOOLEAN IS BEGIN"
						+ " RETURN CASE v WHEN 'true' THEN TRUE WHEN 'false' THEN FALSE END; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bna_pkg", "DROP TYPE bna_flags_t", "DROP TYPE bna_flag_list_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("a return value: NULL as false into a primitive, as true into a Boolean; without nullAs, refused")
	void return_value() {
		assertThat(flagged.flagOf(null)).isFalse();
		assertThat(flagged.flagOf("S")).isTrue();
		assertThat(flagged.flagOrTrue(null)).isTrue();
		assertThat(flagged.flagOrTrue("N")).isFalse();
		assertThatThrownBy(() -> flagged.strictFlagOf(null)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NULL does not fit in boolean; declare Boolean");
		assertThatThrownBy(() -> flagged.flagOf("X")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cannot convert 'X' to boolean: expected 'S' or 'N'");
	}

	@Test
	@DisplayName("an OUT and an IN OUT: NULL as false")
	void out_and_in_out() {
		PlsqlOut<Boolean> out = new PlsqlOut<>();
		flagged.flagOut(null, out);
		assertThat(out.get()).isFalse();
		PlsqlOut<Boolean> inOut = PlsqlOut.of(null);
		flagged.flagInOut(inOut);
		assertThat(inOut.get()).isFalse();
	}

	@Test
	@DisplayName("sending is unchanged: null as NULL, false as the false literal")
	void sending() {
		assertThat(flagged.flagSent(null)).isEqualTo("NULL");
		assertThat(flagged.flagSent(false)).isEqualTo("N");
		assertThat(flagged.flagSent(true)).isEqualTo("S");
	}

	@Test
	@DisplayName("an OBJECT's attributes, a CHAR(1) and a NUMBER(1), into a record and a JavaBean")
	void attributes() {
		assertThat(flagged.flagsOf(null, null)).isEqualTo(new Flags(false, true));
		assertThat(flagged.flagsOf("S", 0L)).isEqualTo(new Flags(true, false));
		FlagsBean bean = flagged.beanOf(null, null);
		assertThat(bean.isActive()).isFalse();
		assertThat(bean.getVip()).isTrue();
		assertThatThrownBy(() -> flagged.strictFlagsOf(null, null)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NULL does not fit in boolean");
	}

	@Test
	@DisplayName("a RECORD's fields, a cursor's columns, a collection's elements and a block's :result")
	void other_paths() {
		assertThat(flagged.recordOf(null, null)).isEqualTo(new Flags(false, true));
		assertThat(flagged.rowsOf()).containsExactly(new Flags(false, true), new Flags(true, false));
		assertThat(flagged.flagList()).containsExactly(true, false, false);
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.result(null)).isFalse();
		assertThat(blocks.result("S")).isTrue();
	}

	@Test
	@DisplayName("a block's BOOLEAN with nullAs alone stays a BOOLEAN, :result and a bind alike, as a routine's (#553)")
	void block_boolean_with_null_as_alone() {
		assumePlsqlBooleanBound();
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		if (!nullBooleanOutputMisread()) {
			// driver 23 reads a null BOOLEAN from a block as true or false before 23ai, which the library warns of: see
			// NullBooleanOutputTest
			assertThat(blocks.nativeResult(null)).isFalse();
		}
		assertThat(blocks.nativeResult("true")).isTrue();
		assertThat(blocks.nativeResult("false")).isFalse();
		assertThat(blocks.nativeBind(true)).isEqualTo("yes");
		assertThat(blocks.nativeBind(false)).isEqualTo("no");
		assertThat(blocks.nativeBind(null)).isEqualTo("null");
	}

	@Test
	@DisplayName("a dictionary BOOLEAN, which has no literals: nullAs applies to its NULL")
	void dictionary_boolean() {
		assertThat(flagged.boolOf(null)).isFalse();
		assertThat(flagged.boolOf("true")).isTrue();
		assertThat(flagged.boolOf("false")).isFalse();
	}

	@Test
	@DisplayName("validate passes")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(flagged)).doesNotThrowAnyException();
	}

}
