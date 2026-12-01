package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.inOut;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A stub's {@code CHAR} and {@code NCHAR} {@code OUT}, as a call reads it (#216): PL/SQL pads the stub's value to the
 * bind's length, as it pads a routine's, and the blanks come off the same way; a tab is kept; a return value keeps its
 * own blanks. The real routines fail.
 */
class StubCharOutTest {

	@PlsqlPackage("SCO_PKG")
	interface Chars {
		@PlsqlRoutine("CODE_OUT") void codeOut(BigDecimal pId, PlsqlOut<String> pCode);

		@PlsqlRoutine("CODE_INOUT") void codeInOut(PlsqlOut<String> pCode);

		@PlsqlRoutine("NCODE_OUT") void ncodeOut(BigDecimal pId, PlsqlOut<String> pCode);

		@PlsqlRoutine("CODE_OF") String codeOf(BigDecimal pId);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Chars chars;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE sco_pkg AS PROCEDURE code_out(p_id NUMBER, p_code OUT CHAR);"
						+ " PROCEDURE code_inout(p_code IN OUT CHAR); PROCEDURE ncode_out(p_id NUMBER, p_code OUT NCHAR);"
						+ " FUNCTION code_of(p_id NUMBER) RETURN CHAR; END;",
				"CREATE OR REPLACE PACKAGE BODY sco_pkg AS"
						+ " PROCEDURE code_out(p_id NUMBER, p_code OUT CHAR) IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE code_inout(p_code IN OUT CHAR) IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE ncode_out(p_id NUMBER, p_code OUT NCHAR) IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION code_of(p_id NUMBER) RETURN CHAR IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		chars = PlsqlPackages.create(Chars.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub's OUT CHAR, with blanks of its own and with a tab: the padding off, the tab kept")
	void out_char() {
		Chars mock = mocks.mock(Chars.class);
		doNothing().when(mock).codeOut(eq(BigDecimal.ONE), out("ab"));
		doNothing().when(mock).codeOut(eq(BigDecimal.valueOf(2)), out("ab  "));
		doNothing().when(mock).codeOut(eq(BigDecimal.TEN), out("ab\t"));

		PlsqlOut<String> code = new PlsqlOut<>();
		chars.codeOut(BigDecimal.ONE, code);
		assertThat(code.get()).isEqualTo("ab");
		chars.codeOut(BigDecimal.valueOf(2), code);
		assertThat(code.get()).isEqualTo("ab");
		chars.codeOut(BigDecimal.TEN, code);
		assertThat(code.get()).isEqualTo("ab\t");
	}

	@Test
	@DisplayName("a stub's IN OUT CHAR, set whatever came in, and set when 'ab' came in")
	void in_out_char() {
		Chars mock = mocks.mock(Chars.class);
		doNothing().when(mock).codeInOut(inOut("ab", "CE"));

		PlsqlOut<String> code = PlsqlOut.of("ab");
		chars.codeInOut(code);
		assertThat(code.get()).isEqualTo("CE");
	}

	@Test
	@DisplayName("a stub's OUT NCHAR")
	void out_nchar() {
		Chars mock = mocks.mock(Chars.class);
		doNothing().when(mock).ncodeOut(eq(BigDecimal.ONE), out("中文"));

		PlsqlOut<String> code = new PlsqlOut<>();
		chars.ncodeOut(BigDecimal.ONE, code);
		assertThat(code.get()).isEqualTo("中文");
	}

	@Test
	@DisplayName("a stub's CHAR return value keeps its own blanks, as a routine's does")
	void return_value() {
		Chars mock = mocks.mock(Chars.class);
		when(mock.codeOf(BigDecimal.ONE)).thenReturn("ab  ");

		assertThat(chars.codeOf(BigDecimal.ONE)).isEqualTo("ab  ");
	}
}
