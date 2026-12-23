package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code NaN} and the infinities where no type holds them, on every path: a {@code NUMBER} attribute and element, which
 * a parameter's check did not reach, and a {@code VARCHAR2}, whose refusal named a fraction a {@code NaN} has not
 * (#570).
 */
class NonFiniteToNumberTest extends OracleIntegrationTest {

	public record Holder(Double n) {
	}

	@PlsqlPackage("NFN_PKG")
	interface Numbers {
		@PlsqlRoutine("OBJ_OF") String objectOf(Holder holder);

		@PlsqlRoutine("COUNT_OF") Integer countOf(List<Double> numbers);

		@PlsqlRoutine("TEXT_OF") String textOf(Double text);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE nfn_obj_t AS OBJECT (n NUMBER)",
				"CREATE OR REPLACE TYPE nfn_nums_t AS TABLE OF NUMBER",
				"CREATE OR REPLACE PACKAGE nfn_pkg AS FUNCTION obj_of(o nfn_obj_t) RETURN VARCHAR2;"
						+ " FUNCTION count_of(t nfn_nums_t) RETURN NUMBER; FUNCTION text_of(p VARCHAR2) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY nfn_pkg AS"
						+ " FUNCTION obj_of(o nfn_obj_t) RETURN VARCHAR2 IS BEGIN RETURN TO_CHAR(o.n); END;"
						+ " FUNCTION count_of(t nfn_nums_t) RETURN NUMBER IS BEGIN RETURN t.COUNT; END;"
						+ " FUNCTION text_of(p VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN p; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE nfn_pkg", "DROP TYPE nfn_obj_t", "DROP TYPE nfn_nums_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("NaN and an infinity as a NUMBER attribute: refused, as a NUMBER parameter refuses them")
	void attribute() {
		Numbers numbers = pkg(Numbers.class);
		assertThatThrownBy(() -> numbers.objectOf(new Holder(Double.NaN))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("holds no NaN nor infinity").hasMessageContaining("BINARY_DOUBLE");
		assertThatThrownBy(() -> numbers.objectOf(new Holder(Double.POSITIVE_INFINITY)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("holds no NaN nor infinity");
	}

	@Test
	@DisplayName("NaN and an infinity as an element of a collection of NUMBER: refused, as a NUMBER parameter refuses them")
	void element() {
		Numbers numbers = pkg(Numbers.class);
		assertThatThrownBy(() -> numbers.countOf(List.of(1.5, Double.NaN))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("element 2").hasMessageContaining("holds no NaN nor infinity");
		assertThatThrownBy(() -> numbers.countOf(List.of(Double.NEGATIVE_INFINITY)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("holds no NaN nor infinity");
	}

	@Test
	@DisplayName("NaN and an infinity to a VARCHAR2: refused for what they are, not for a fraction they have not")
	void text() {
		Numbers numbers = pkg(Numbers.class);
		assertThatThrownBy(() -> numbers.textOf(Double.NaN)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NaN is not a finite number").hasMessageNotContaining("has a fraction");
		assertThatThrownBy(() -> numbers.textOf(Double.POSITIVE_INFINITY)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Infinity is not a finite number").hasMessageNotContaining("has a fraction");
	}
}
