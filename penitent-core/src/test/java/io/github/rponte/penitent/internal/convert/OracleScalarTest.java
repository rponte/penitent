package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How a type's checks read the dictionary's spellings (#236): precisions and runs of blanks are ignored, case too, so
 * that {@code TIMESTAMP(6) WITH TIME ZONE} is a {@code TIMESTAMP} and {@code INTERVAL DAY(3) TO SECOND(2)} an
 * {@code INTERVAL DAY TO SECOND}. Pinned before checking a type stopped compiling a regex, and the same after.
 */
class OracleScalarTest {

	@Test
	@DisplayName("a type without a precision is itself, whatever its case")
	void plain_types() {
		assertThat(OracleScalar.of("NUMBER").isNumber()).isTrue();
		assertThat(OracleScalar.of("number").isNumber()).isTrue();
		assertThat(OracleScalar.of("VARCHAR2").isText()).isTrue();
		assertThat(OracleScalar.of("PL/SQL BOOLEAN").isBoolean()).isTrue();
		assertThat(OracleScalar.of("PL/SQL LONG").isText()).isTrue();
		assertThat(OracleScalar.of("LONG RAW").isLongRaw()).isTrue();
		assertThat(OracleScalar.of("PL/SQL LONG RAW").isRaw()).isTrue();
		assertThat(OracleScalar.of("DATE").isDateTime()).isTrue();
		assertThat(OracleScalar.of("DOUBLE PRECISION").isNumber()).isTrue();
	}

	@Test
	@DisplayName("precisions are ignored, both of an interval's")
	void precisions() {
		assertThat(OracleScalar.of("TIMESTAMP(6)").isDateTime()).isTrue();
		assertThat(OracleScalar.of("TIMESTAMP(6) WITH TIME ZONE").isDateTime()).isTrue();
		assertThat(OracleScalar.of("TIMESTAMP(9) WITH LOCAL TIME ZONE").isDateTime()).isTrue();
		assertThat(OracleScalar.of("INTERVAL DAY(3) TO SECOND(2)").isDayToSecond()).isTrue();
		assertThat(OracleScalar.of("INTERVAL YEAR(4) TO MONTH").isYearToMonth()).isTrue();
		assertThat(OracleScalar.of("VARCHAR2(30)").isText()).isTrue();
		assertThat(OracleScalar.of("NUMBER(10,2)").isNumber()).isTrue();
		assertThat(OracleScalar.of("RAW(16)").isRaw()).isTrue();
	}

	@Test
	@DisplayName("runs of blanks are one, and the blanks around are ignored")
	void blanks() {
		assertThat(OracleScalar.of("INTERVAL  DAY TO   SECOND").isDayToSecond()).isTrue();
		assertThat(OracleScalar.of(" NUMBER ").isNumber()).isTrue();
		assertThat(OracleScalar.of("LONG  RAW").isLongRaw()).isTrue();
		assertThat(OracleScalar.of("interval day(2) to second(6)").isDayToSecond()).isTrue();
	}

	@Test
	@DisplayName("no type is nothing")
	void no_type() {
		OracleScalar none = OracleScalar.of(null);
		assertThat(none.isNumber()).isFalse();
		assertThat(none.isText()).isFalse();
		assertThat(none.isBoolean()).isFalse();
		assertThat(none.isDateTime()).isFalse();
	}

	@Test
	@DisplayName("a PLS_TYPE decides an integer, as an INTEGER parameter is a NUMBER in DATA_TYPE")
	void pls_type() {
		assertThat(new OracleScalar("NUMBER", "INTEGER", null, null).isInteger()).isTrue();
		assertThat(new OracleScalar("BINARY_INTEGER", "PLS_INTEGER", null, null).isInteger()).isTrue();
		assertThat(new OracleScalar("NUMBER", null, 10, 0).isInteger()).isTrue();
		assertThat(new OracleScalar("NUMBER", null, 10, 2).isInteger()).isFalse();
	}
}
