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

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * The literals of {@code @PlsqlBoolean} on a number (#197): compared as numbers, so that {@code "1.0"} and
 * {@code "01"} are {@code 1}; and a literal that is not a number refused by {@code validate} and before a call runs,
 * on a parameter, a return value, an attribute and a collection's element, not when a value fails to convert.
 */
class BooleanNumericLiteralsTest extends OracleIntegrationTest {

	public record Declared(@PlsqlBoolean(trueValue = "1.0", falseValue = "00") Boolean flag) {
	}

	public record Wrong(@PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean flag) {
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongColumn {
		/** A cursor's NUMBER column, known as the cursor opens: its literal refused then, before any row (#457). */
		@PlsqlRoutine("ROWS_OF") List<Wrong> rows();

		@PlsqlRoutine("ROWS_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N") List<Boolean> flags();
	}

	@PlsqlPackage("BNL_PKG")
	interface Numbers {
		@PlsqlRoutine("ECHO") @PlsqlBoolean(trueValue = "1.0", falseValue = "0.00")
		Boolean echoDecimal(@PlsqlBoolean(trueValue = "1.0", falseValue = "0.00") Boolean flag);

		@PlsqlRoutine("ECHO") @PlsqlBoolean(trueValue = "01", falseValue = "-1")
		Boolean echoPadded(@PlsqlBoolean(trueValue = "01", falseValue = "-1") Boolean flag);

		@PlsqlRoutine("REPORT") String report(@PlsqlBoolean(trueValue = "1.0", falseValue = "-1") Boolean flag);

		@PlsqlRoutine("OBJ_ECHO") Declared objectEcho(Declared flags);
	}

	@PlsqlPackage("BNL_PKG")
	interface BinaryFloat {
		/** A literal a BINARY_FLOAT does not hold, as an element or an attribute refuses it (#555). */
		@PlsqlRoutine("FLOAT_OF") String floatOf(@PlsqlBoolean(trueValue = "1.123456789", falseValue = "0") Boolean flag);
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongParameter {
		@PlsqlRoutine("REPORT") String report(@PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean flag);
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongReturn {
		@PlsqlRoutine("ECHO") @PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean echo(Long flag);
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongAttribute {
		@PlsqlRoutine("OBJ_ECHO") Wrong objectEcho(Wrong flags);
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongElement {
		@PlsqlRoutine("NUMS_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N") List<Boolean> numbers();
	}

	@PlsqlPackage("BNL_PKG")
	interface WrongNestedElement {
		/** A collection of collections of NUMBER: the literal is checked against the innermost element (#559). */
		@PlsqlRoutine("MATRIX_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N") List<List<Boolean>> matrix();
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE bnl_obj_t AS OBJECT (flag NUMBER)",
				"CREATE OR REPLACE TYPE bnl_nums_t AS TABLE OF NUMBER",
				"CREATE OR REPLACE TYPE bnl_matrix_t AS TABLE OF bnl_nums_t",
				"CREATE OR REPLACE PACKAGE bnl_pkg AS FUNCTION echo(flag NUMBER) RETURN NUMBER;"
						+ " FUNCTION report(flag NUMBER) RETURN VARCHAR2; FUNCTION obj_echo(o bnl_obj_t) RETURN bnl_obj_t;"
						+ " FUNCTION nums_of RETURN bnl_nums_t; FUNCTION float_of(flag BINARY_FLOAT) RETURN VARCHAR2;"
						+ " FUNCTION matrix_of RETURN bnl_matrix_t;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR; END;",
				"CREATE OR REPLACE PACKAGE BODY bnl_pkg AS FUNCTION echo(flag NUMBER) RETURN NUMBER IS BEGIN RETURN flag; END;"
						+ " FUNCTION report(flag NUMBER) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(flag), 'NULL'); END;"
						+ " FUNCTION obj_echo(o bnl_obj_t) RETURN bnl_obj_t IS BEGIN RETURN o; END;"
						+ " FUNCTION nums_of RETURN bnl_nums_t IS BEGIN RETURN bnl_nums_t(1, 0); END;"
						+ " FUNCTION float_of(flag BINARY_FLOAT) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(flag); END;"
						+ " FUNCTION matrix_of RETURN bnl_matrix_t IS BEGIN RETURN bnl_matrix_t(bnl_nums_t(1, 0)); END;"
						+ " FUNCTION rows_of RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN OPEN c FOR SELECT 1 flag FROM dual"
						+ " UNION ALL SELECT 0 FROM dual; RETURN c; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bnl_pkg", "DROP TYPE bnl_obj_t", "DROP TYPE bnl_matrix_t", "DROP TYPE bnl_nums_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("declared literals compared as numbers: 1.0 and 0.00, 01 and -1, both ways")
	void compared_as_numbers() {
		Numbers numbers = pkg(Numbers.class);
		assertThat(numbers.echoDecimal(true)).isTrue();
		assertThat(numbers.echoDecimal(false)).isFalse();
		assertThat(numbers.echoPadded(true)).isTrue();
		assertThat(numbers.echoPadded(false)).isFalse();
		assertThat(numbers.report(true)).isEqualTo("1");
		assertThat(numbers.report(false)).isEqualTo("-1");
		assertThat(numbers.objectEcho(new Declared(true))).isEqualTo(new Declared(true));
		assertThat(numbers.objectEcho(new Declared(false))).isEqualTo(new Declared(false));
		PlsqlPackages.validate(numbers);
	}

	@Test
	@DisplayName("a literal a BINARY_FLOAT parameter does not hold: refused by validate and before the call, as an"
			+ " element's and an attribute's, rather than rounded (#555)")
	void binary_float_parameter() {
		BinaryFloat flags = pkg(BinaryFloat.class);
		String refusal = "FLAG of PENITENT_IT_CORE.BNL_PKG.FLOAT_OF: the literal 1.123456789 is not held by a BINARY_FLOAT";
		assertThatThrownBy(() -> PlsqlPackages.validate(flags)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
		assertThatThrownBy(() -> flags.floatOf(false)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
	}

	@Test
	@DisplayName("a literal that is not a number, on a NUMBER parameter: refused by validate and before the call")
	void wrong_parameter() {
		WrongParameter wrong = pkg(WrongParameter.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAG of PENITENT_IT_CORE.BNL_PKG.REPORT is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
		assertThatThrownBy(() -> wrong.report(null)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAG of PENITENT_IT_CORE.BNL_PKG.REPORT is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a literal that is not a number, on a NUMBER return value: refused by validate and before the call")
	void wrong_return() {
		WrongReturn wrong = pkg(WrongReturn.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of PENITENT_IT_CORE.BNL_PKG.ECHO is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
		assertThatThrownBy(() -> wrong.echo(1L)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of PENITENT_IT_CORE.BNL_PKG.ECHO is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a literal that is not a number, on a NUMBER attribute: refused by validate")
	void wrong_attribute() {
		WrongAttribute wrong = pkg(WrongAttribute.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAG of PENITENT_IT_CORE.BNL_OBJ_T is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a literal that is not a number, on a collection of NUMBER: refused by validate")
	void wrong_element() {
		WrongElement wrong = pkg(WrongElement.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("an element of PENITENT_IT_CORE.BNL_NUMS_T is NUMBER, and the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a literal that is not a number, on a collection of collections of NUMBER: refused by validate (#559)")
	void wrong_nested_element() {
		WrongNestedElement wrong = pkg(WrongNestedElement.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the literal 'S' of @PlsqlBoolean is not a number");
	}

	@Test
	@DisplayName("a literal that is not a number, on a cursor's NUMBER column: refused as the cursor opens, before any row,"
			+ " a record's and a scalar's (#457)")
	void wrong_column() {
		WrongColumn wrong = pkg(WrongColumn.class);
		assertThatThrownBy(wrong::rows).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("flag: the cursor's column FLAG is NUMBER, and the literal 'S' of @PlsqlBoolean is"
						+ " not a number");
		assertThatThrownBy(wrong::flags).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the cursor's column FLAG is NUMBER, and the literal 'S' of @PlsqlBoolean is not a"
						+ " number");
	}
}
