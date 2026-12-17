package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * A null into an overload of PLS_INTEGER runs the version the Java type picked (#488): bound as VARCHAR, it ran the
 * VARCHAR2 version, or failed with ORA-06550 beside a DATE one.
 */
class PlsIntegerNullOverloadTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_PLS_OVERLOAD")
	interface Overload {
		String orText(Integer value);

		String orText(String value);

		String orDate(Integer value);

		String orDate(LocalDate value);

		String orNatural(Integer value);

		String orNatural(String value);
	}

	private final Overload overload = pkg(Overload.class);

	@Test
	@DisplayName("a null Integer runs the PLS_INTEGER version, beside a VARCHAR2 one")
	void beside_text() {
		assertThat(overload.orText((Integer) null)).isEqualTo("PLS_INTEGER NULL");
		assertThat(overload.orText(5)).isEqualTo("PLS_INTEGER 5");
		assertThat(overload.orText((String) null)).isEqualTo("VARCHAR2 NULL");
		assertThat(overload.orText("a")).isEqualTo("VARCHAR2 a");
	}

	@Test
	@DisplayName("a null Integer runs the BINARY_INTEGER version, beside a DATE one")
	void beside_date() {
		assertThat(overload.orDate((Integer) null)).isEqualTo("BINARY_INTEGER NULL");
		assertThat(overload.orDate(5)).isEqualTo("BINARY_INTEGER 5");
		assertThat(overload.orDate((LocalDate) null)).isEqualTo("DATE NULL");
		assertThat(overload.orDate(LocalDate.of(2026, 12, 17))).isEqualTo("DATE 2026-12-17");
	}

	@Test
	@DisplayName("a null Integer runs the NATURAL version, a subtype, beside a VARCHAR2 one")
	void subtype_beside_text() {
		assertThat(overload.orNatural((Integer) null)).isEqualTo("NATURAL NULL");
		assertThat(overload.orNatural(5)).isEqualTo("NATURAL 5");
		assertThat(overload.orNatural((String) null)).isEqualTo("VARCHAR2 NULL");
	}
}
