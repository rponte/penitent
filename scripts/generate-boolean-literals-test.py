#!/usr/bin/env python3
# Generates penitent-core's BooleanLiteralsTest: a flag in every text and number type, with the default and declared
# literals, case and blanks, NULL, an unknown literal and nullAs (#197). Run from the repository's root, after changing
# the matrix:
#
#     python3 scripts/generate-boolean-literals-test.py
text = ["VARCHAR2", "CHAR", "NCHAR", "NVARCHAR2", "CLOB", "NCLOB"]
nums = ["NUMBER", "INTEGER", "PLS_INTEGER", "BINARY_INTEGER", "FLOAT"]
def n(t): return t.lower().replace("_", "")
spec, body, methods = [], [], []
for t in text + nums:
    k = n(t); numeric = t in nums
    conv = "TO_NUMBER(v)" if numeric else "v"
    spec.append(f" FUNCTION r_{k}(v VARCHAR2) RETURN {t}; FUNCTION w_{k}(p {t}) RETURN VARCHAR2;")
    body.append(f" FUNCTION r_{k}(v VARCHAR2) RETURN {t} IS BEGIN RETURN {conv}; END;"
                f" FUNCTION w_{k}(p {t}) RETURN VARCHAR2 IS BEGIN RETURN CASE WHEN p IS NULL THEN 'NULL' ELSE TO_CHAR(p) END; END;")
    methods.append(f'\t\t@PlsqlRoutine("R_{k.upper()}") Boolean read{k.capitalize()}(String v);')
    methods.append(f'\t\t@PlsqlRoutine("R_{k.upper()}") @PlsqlBoolean(nullAs = NullAs.FALSE) Boolean read{k.capitalize()}NullAsFalse(String v);')
    methods.append(f'\t\t@PlsqlRoutine("W_{k.upper()}") String write{k.capitalize()}(Boolean p);')
    if not numeric:
        methods.append(f'\t\t@PlsqlRoutine("R_{k.upper()}") @PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean read{k.capitalize()}Sn(String v);')
        methods.append(f'\t\t@PlsqlRoutine("W_{k.upper()}") String write{k.capitalize()}Sn(@PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean p);')
tests = []
for t in text:
    k = n(t).capitalize()
    tests.append(f'''
	@Test
	@DisplayName("{t}: Y and N by default, read ignoring case and the blanks around, and written as declared")
	void {n(t)}_default_literals() {{
		assertThat(flags.read{k}("Y")).isTrue();
		assertThat(flags.read{k}("N")).isFalse();
		assertThat(flags.read{k}("y")).isTrue();
		assertThat(flags.read{k}(" n ")).isFalse();
		assertThat(flags.read{k}(null)).isNull();
		assertThat(flags.write{k}(true)).isEqualTo("Y");
		assertThat(flags.write{k}(false)).isEqualTo("N");
		assertThat(flags.write{k}(null)).isEqualTo("NULL");
		assertThatThrownBy(() -> flags.read{k}("X")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("cannot convert 'X' to boolean: expected 'Y' or 'N'. Use @PlsqlBoolean to declare other literals.");
	}}

	@Test
	@DisplayName("{t}: S and N declared, read ignoring case, Y refused, and written as declared")
	void {n(t)}_declared_literals() {{
		assertThat(flags.read{k}Sn("S")).isTrue();
		assertThat(flags.read{k}Sn("s")).isTrue();
		assertThat(flags.read{k}Sn(" N ")).isFalse();
		assertThat(flags.write{k}Sn(true)).isEqualTo("S");
		assertThat(flags.write{k}Sn(false)).isEqualTo("N");
		assertThatThrownBy(() -> flags.read{k}Sn("Y")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("cannot convert 'Y' to boolean: expected 'S' or 'N'. Use @PlsqlBoolean to declare other literals.");
	}}

	@Test
	@DisplayName("{t}: nullAs = FALSE reads NULL as false, and an unknown literal stays refused")
	void {n(t)}_null_as_false() {{
		assertThat(flags.read{k}NullAsFalse(null)).isFalse();
		assertThat(flags.read{k}NullAsFalse("Y")).isTrue();
		assertThatThrownBy(() -> flags.read{k}NullAsFalse("X")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("cannot convert 'X' to boolean");
	}}''')
for t in nums:
    k = n(t).capitalize()
    tests.append(f'''
	@Test
	@DisplayName("{t}: 1 and 0, NULL, an unknown number refused, and nullAs = FALSE with the type's literals")
	void {n(t)}_literals() {{
		assertThat(flags.read{k}("1")).isTrue();
		assertThat(flags.read{k}("0")).isFalse();
		assertThat(flags.read{k}(null)).isNull();
		assertThat(flags.write{k}(true)).isEqualTo("1");
		assertThat(flags.write{k}(false)).isEqualTo("0");
		assertThat(flags.write{k}(null)).isEqualTo("NULL");
		assertThatThrownBy(() -> flags.read{k}("2")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("cannot convert '2' to boolean: expected '1' or '0'. Use @PlsqlBoolean to declare other literals.");
		assertThat(flags.read{k}NullAsFalse(null)).isFalse();
		assertThat(flags.read{k}NullAsFalse("1")).isTrue();
	}}''')
java = '''package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A Java boolean in each Oracle type that holds a flag (#197): a text, VARCHAR2, CHAR, NCHAR, NVARCHAR2, CLOB and
 * NCLOB, with Y and N by default; a number, NUMBER, INTEGER, PLS_INTEGER, BINARY_INTEGER and FLOAT, with 1 and 0. Read
 * as a return value, ignoring case and the blanks around; written as a parameter, as declared. An unknown literal is
 * refused; NULL is null, or what {@code nullAs} says. A PLS_INTEGER and a BINARY_INTEGER were read with Y and N, and a
 * CLOB and an NCLOB as the text of the driver's object. Generated by scripts/generate-boolean-literals-test.py.
 */
class BooleanLiteralsTest extends OracleIntegrationTest {

	@PlsqlPackage("BLT_PKG")
	interface Flags {
''' + "\n".join(methods) + '''
	}

	private final Flags flags = pkg(Flags.class);

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE PACKAGE blt_pkg AS''' + "".join(spec) + ''' END;",
				"CREATE OR REPLACE PACKAGE BODY blt_pkg AS''' + "".join(body) + ''' END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE blt_pkg");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}
''' + "".join(tests) + "\n}\n"
open("penitent-core/src/test/java/io/github/rponte/penitent/integration/BooleanLiteralsTest.java", "w").write(java)
