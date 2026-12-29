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
		assertThat(ScalarSpelling.of("NUMBER(*,0)")).isEqualTo(new OracleScalar("NUMBER", null, null, 0));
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
		assertThatThrownBy(() -> ScalarSpelling.of("CLOB(10)")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("takes nothing in parentheses");
		assertThatThrownBy(() -> ScalarSpelling.of("TIMESTAMP(12)")).isInstanceOf(IllegalArgumentException.class);
	}
}
