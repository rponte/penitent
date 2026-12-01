package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A national argument, of an {@code NVARCHAR2}, an {@code NCHAR} or an {@code NCLOB}, recorded for {@code verify} in the
 * national character set's own bytes (#215): recorded as text, it went through the database's character set, which, if
 * not Unicode, turns what it cannot hold into the same replacement character, so that {@code '中'} and {@code '日'}
 * would be one call. Verified by its value, told apart from another, and listed as text when a verification fails.
 */
class StubNationalTextTest {

	@PlsqlPackage("SNT_PKG")
	interface Texts {
		@PlsqlRoutine("NV_OF") BigDecimal nvOf(String pText);

		@PlsqlRoutine("NC_OF") BigDecimal ncOf(String pText);

		@PlsqlRoutine("NCLOB_OF") BigDecimal nclobOf(String pText);
	}

	private static final String EMOJI = "😀";

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Texts texts;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE snt_pkg AS FUNCTION nv_of(p_text NVARCHAR2) RETURN NUMBER;"
						+ " FUNCTION nc_of(p_text NCHAR) RETURN NUMBER; FUNCTION nclob_of(p_text NCLOB) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY snt_pkg AS"
						+ " FUNCTION nv_of(p_text NVARCHAR2) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION nc_of(p_text NCHAR) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION nclob_of(p_text NCLOB) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		texts = PlsqlPackages.create(Texts.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("an NVARCHAR2 argument verified by its value, CJK and an emoji, and told apart from another")
	void nvarchar2() {
		Texts mock = mocks.mock(Texts.class);
		when(mock.nvOf("中" + EMOJI)).thenReturn(BigDecimal.ONE);

		assertThat(texts.nvOf("中" + EMOJI)).isEqualByComparingTo("1");
		verify(mock).nvOf("中" + EMOJI);
		verify(mock, never()).nvOf("日" + EMOJI);
	}

	@Test
	@DisplayName("an NCHAR argument verified by its value, and told apart from another")
	void nchar() {
		Texts mock = mocks.mock(Texts.class);
		when(mock.ncOf("中文")).thenReturn(BigDecimal.ONE);

		assertThat(texts.ncOf("中文")).isEqualByComparingTo("1");
		verify(mock).ncOf("中文");
		verify(mock, never()).ncOf("日本");
	}

	@Test
	@DisplayName("an NCLOB argument above 32 KB, with CJK and an emoji, verified by its value")
	void nclob() {
		Texts mock = mocks.mock(Texts.class);
		String large = ("中文 ação " + EMOJI).repeat(4_000);
		when(mock.nclobOf(large)).thenReturn(BigDecimal.ONE);

		assertThat(texts.nclobOf(large)).isEqualByComparingTo("1");
		verify(mock).nclobOf(large);
		verify(mock, never()).nclobOf(large + "x");
	}

	@Test
	@DisplayName("null and an empty text, verified")
	void null_and_empty() {
		Texts mock = mocks.mock(Texts.class);
		when(mock.nvOf(null)).thenReturn(BigDecimal.TEN);

		assertThat(texts.nvOf(null)).isEqualByComparingTo("10");
		verify(mock).nvOf(null);
		verify(mock, never()).nvOf("中");
	}

	@Test
	@DisplayName("a failed verification lists a national argument as its text")
	void listed_as_text() {
		Texts mock = mocks.mock(Texts.class);
		when(mock.nvOf("中文")).thenReturn(BigDecimal.ONE);
		texts.nvOf("中文");

		assertThatThrownBy(() -> verify(mock).nvOf("日本")).isInstanceOf(AssertionError.class)
				.hasMessageContaining("1. ('中文')");
	}
}
