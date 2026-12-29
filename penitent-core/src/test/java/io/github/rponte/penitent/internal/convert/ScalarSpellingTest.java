package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A block's scalar type as PL/SQL spells it, read into the scalar the dictionary would give an attribute (#602): a
 * text's length and semantics, a number's precision and scale, an interval's precisions; a composite's name is none;
 * a scalar's name in a form PL/SQL does not take is refused, saying the forms it takes.
 */
class ScalarSpellingTest {

	@Test
	@DisplayName("a text and a RAW: the length, and BYTE or CHAR when spelled")
	void sized() {
		assertThat(ScalarSpelling.of("VARCHAR2(10)")).isEqualTo(new OracleScalar("VARCHAR2", null, null, null, 10, null));
		assertThat(ScalarSpelling.of("varchar2( 10  char )"))
				.isEqualTo(new OracleScalar("VARCHAR2", null, null, null, 10, "C"));
		assertThat(ScalarSpelling.of("CHAR(3 BYTE)")).isEqualTo(new OracleScalar("CHAR", null, null, null, 3, "B"));
		assertThat(ScalarSpelling.of("NVARCHAR2(5)")).isEqualTo(new OracleScalar("NVARCHAR2", null, null, null, 5, null));
		assertThat(ScalarSpelling.of("RAW(16)")).isEqualTo(new OracleScalar("RAW", null, null, null, 16, null));
		assertThat(ScalarSpelling.of("VARCHAR2")).isEqualTo(OracleScalar.of("VARCHAR2"));
	}

	@Test
	@DisplayName("a number: NUMBER(p) is NUMBER(p,0), an integer; NUMBER alone has no scale")
	void numbers() {
		assertThat(ScalarSpelling.of("NUMBER(10,2)")).isEqualTo(new OracleScalar("NUMBER", null, 10, 2));
		assertThat(ScalarSpelling.of("NUMBER(10)").isInteger()).isTrue();
		assertThat(ScalarSpelling.of("NUMBER(10,2)").isInteger()).isFalse();
		assertThat(ScalarSpelling.of("NUMBER").isInteger()).isFalse();
		assertThat(ScalarSpelling.of("PLS_INTEGER").isInteger()).isTrue();
		assertThat(ScalarSpelling.of("binary_double")).isEqualTo(OracleScalar.of("BINARY_DOUBLE"));
	}

	@Test
	@DisplayName("times and intervals, with their precisions")
	void times() {
		assertThat(ScalarSpelling.of("DATE")).isEqualTo(OracleScalar.of("DATE"));
		assertThat(ScalarSpelling.of("timestamp(3) with local time zone"))
				.isEqualTo(OracleScalar.of("TIMESTAMP(3) WITH LOCAL TIME ZONE"));
		assertThat(ScalarSpelling.of("TIMESTAMP WITH TIME ZONE")).isEqualTo(OracleScalar.of("TIMESTAMP WITH TIME ZONE"));
		assertThat(ScalarSpelling.of("INTERVAL DAY(3) TO SECOND(2)"))
				.isEqualTo(new OracleScalar("INTERVAL DAY TO SECOND", null, 3, 2));
		assertThat(ScalarSpelling.of("INTERVAL YEAR TO MONTH"))
				.isEqualTo(new OracleScalar("INTERVAL YEAR TO MONTH", null, null, null));
	}

	@Test
	@DisplayName("STANDARD's other names for a type: STRING, CHARACTER VARYING, CHARACTER, SIMPLE_FLOAT, SIMPLE_DOUBLE")
	void synonyms() {
		assertThat(ScalarSpelling.of("STRING(10)")).isEqualTo(new OracleScalar("VARCHAR2", null, null, null, 10, null));
		assertThat(ScalarSpelling.of("character varying(5 char)"))
				.isEqualTo(new OracleScalar("VARCHAR2", null, null, null, 5, "C"));
		assertThat(ScalarSpelling.of("CHAR VARYING(3)")).isEqualTo(new OracleScalar("VARCHAR2", null, null, null, 3, null));
		assertThat(ScalarSpelling.of("CHARACTER(2)")).isEqualTo(new OracleScalar("CHAR", null, null, null, 2, null));
		assertThat(ScalarSpelling.of("SIMPLE_FLOAT")).isEqualTo(OracleScalar.of("BINARY_FLOAT"));
		assertThat(ScalarSpelling.of("SIMPLE_DOUBLE")).isEqualTo(OracleScalar.of("BINARY_DOUBLE"));
	}

	@Test
	@DisplayName("each part within Oracle's range: a length 1 to 32,767, a precision 1 to 38 or 126, a scale -84 to 127")
	void ranges() {
		assertThat(ScalarSpelling.of("VARCHAR2(32767)").length()).isEqualTo(32_767);
		assertThat(ScalarSpelling.of("NUMBER(38,127)")).isEqualTo(new OracleScalar("NUMBER", null, 38, 127));
		assertThat(ScalarSpelling.of("NUMBER(1,-84)")).isEqualTo(new OracleScalar("NUMBER", null, 1, -84));
		assertThat(ScalarSpelling.of("FLOAT(126)")).isEqualTo(new OracleScalar("FLOAT", null, 126, null));
		assertThatThrownBy(() -> ScalarSpelling.of("VARCHAR2(32768)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessage("VARCHAR2(32768) is not an Oracle type as PL/SQL declares it: a length goes from 1 to 32,767,"
						+ " not 32768");
		assertThatThrownBy(() -> ScalarSpelling.of("RAW(0)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("a length goes from 1");
		assertThatThrownBy(() -> ScalarSpelling.of("NUMBER(39)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("a precision goes from 1 to 38, not 39");
		assertThatThrownBy(() -> ScalarSpelling.of("NUMBER(10,128)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("a scale goes from -84 to 127, not 128");
		assertThatThrownBy(() -> ScalarSpelling.of("NUMBER(10,-85)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("a scale goes from -84 to 127, not -85");
		assertThatThrownBy(() -> ScalarSpelling.of("FLOAT(127)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("a precision goes from 1 to 126, not 127");
		assertThatThrownBy(() -> ScalarSpelling.of("FLOAT(10,2)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("without a scale");
		assertThatThrownBy(() -> ScalarSpelling.of("VARCHAR2(99999999999)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("not 99999999999");
	}

	@Test
	@DisplayName("a composite's or a collection's name is no scalar")
	void composites() {
		assertThat(ScalarSpelling.of("ADDRESS_T")).isNull();
		assertThat(ScalarSpelling.of("SHOP.ORDERS_PKG.LINE_T")).isNull();
		assertThat(ScalarSpelling.of("DATE_LIST_T")).isNull();
	}

	@Test
	@DisplayName("a scalar's name in a form PL/SQL does not take is refused, with the forms it takes")
	void malformed() {
		assertThatThrownBy(() -> ScalarSpelling.of("VARCHAR2(abc)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("VARCHAR2(abc) is not an Oracle type as PL/SQL spells it")
				.hasMessageContaining("VARCHAR2(n CHAR)");
		assertThatThrownBy(() -> ScalarSpelling.of("NUMBER(10,2,1)")).isInstanceOf(IllegalArgumentException.class);
		// SQL's, not PL/SQL's: PLS-00201 on 26ai, PLS-00103 before
		assertThatThrownBy(() -> ScalarSpelling.of("NUMBER(*,2)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("NUMBER(p,s)");
		assertThatThrownBy(() -> ScalarSpelling.of("CLOB(10)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("takes nothing in parentheses");
		assertThatThrownBy(() -> ScalarSpelling.of("TIMESTAMP(12)")).isInstanceOf(IllegalArgumentException.class);
	}
}
