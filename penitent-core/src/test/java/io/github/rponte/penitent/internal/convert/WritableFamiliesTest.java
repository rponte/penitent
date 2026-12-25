package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub's scalar, as its type writes it for {@code penitent-test} (#606): a call's checks of a value bound, in their
 * order and with their messages, without the temporary LOB a call binds a text or bytes through, since the stub writes
 * the value as PL/SQL and never sends it.
 */
class WritableFamiliesTest {

	private static OracleType type(String name) {
		return OracleType.of(OracleScalar.of(name));
	}

	private static final BooleanStrategy TEXT = BooleanStrategy.text(null);

	private static final Where WHERE = new Where.Parameter("P_VALUE", "PKG.F");

	@Test
	@DisplayName("NaN and the infinities are refused for a type that does not hold them, naming what the stub gives")
	void not_finite() {
		assertThatThrownBy(() -> type("NUMBER").writable(Double.NaN, TEXT, WHERE, "the value it returns"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("the value it returns");
		assertThatThrownBy(() -> type("VARCHAR2").writable(Float.POSITIVE_INFINITY, TEXT, WHERE, "P_VALUE"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("P_VALUE");
		assertThat(type("BINARY_DOUBLE").writable(Double.NaN, TEXT, WHERE, "P_VALUE")).isEqualTo(Double.NaN);
	}

	@Test
	@DisplayName("a number beyond NUMBER's range is refused as the parameter is NUMBER; a BINARY_DOUBLE holds it")
	void beyond_number() {
		assertThatThrownBy(() -> type("NUMBER").writable(new BigDecimal("1e130"), TEXT, WHERE, "P_VALUE"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("P_VALUE is NUMBER: ");
		assertThat(type("BINARY_DOUBLE").writable(1e130, TEXT, WHERE, "P_VALUE")).isEqualTo(1e130);
	}

	@Test
	@DisplayName("a Boolean is its strategy's literal")
	void boolean_literal() {
		assertThat(type("VARCHAR2").writable(true, BooleanStrategy.text(null), WHERE, "P_FLAG")).isEqualTo("Y");
	}

	@Test
	@DisplayName("a text for a CLOB stays a text, with no temporary LOB, and a text beyond 32,767 bytes is not refused,"
			+ " as a stub did not refuse it (#605)")
	void no_lob_nor_plsql_limit() {
		assertThat(type("CLOB").writable("x", TEXT, WHERE, "P_TEXT")).isEqualTo("x");
		String large = "x".repeat(40_000);
		assertThat(type("VARCHAR2").writable(large, TEXT, WHERE, "P_TEXT")).isEqualTo(large);
	}
}
