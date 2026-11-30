package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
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
 * A stub at the size PL/SQL holds (#215): a text of 32,767 bytes returned, set as an {@code OUT} and an {@code IN OUT},
 * matched as an argument and verified; an {@code NVARCHAR2} of 16,383 characters of three bytes in the database's
 * character set, both ways; bytes of 16,383, the most a stub writes. The real routines fail.
 */
class StubSizeLimitTest {

	@PlsqlPackage("SSL_PKG")
	interface Sizes {
		@PlsqlRoutine("TEXT_OF") String textOf(BigDecimal pId);

		@PlsqlRoutine("TEXT_OUT") void textOut(BigDecimal pId, PlsqlOut<String> pText);

		@PlsqlRoutine("TEXT_INOUT") void textInOut(PlsqlOut<String> pText);

		@PlsqlRoutine("LENGTH_OF") BigDecimal lengthOf(String pText);

		@PlsqlRoutine("NTEXT_OF") String ntextOf(BigDecimal pId);

		@PlsqlRoutine("NLENGTH_OF") BigDecimal nlengthOf(String pText);

		@PlsqlRoutine("RAW_INOUT") void rawInOut(PlsqlOut<byte[]> pBytes);
	}

	private static final int LIMIT = 32_767;

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Sizes sizes;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE ssl_pkg AS FUNCTION text_of(p_id NUMBER) RETURN VARCHAR2;"
						+ " PROCEDURE text_out(p_id NUMBER, p_text OUT VARCHAR2);"
						+ " PROCEDURE text_inout(p_text IN OUT VARCHAR2); FUNCTION length_of(p_text VARCHAR2) RETURN NUMBER;"
						+ " FUNCTION ntext_of(p_id NUMBER) RETURN NVARCHAR2;"
						+ " FUNCTION nlength_of(p_text NVARCHAR2) RETURN NUMBER;"
						+ " PROCEDURE raw_inout(p_bytes IN OUT RAW); END;",
				"CREATE OR REPLACE PACKAGE BODY ssl_pkg AS"
						+ " FUNCTION text_of(p_id NUMBER) RETURN VARCHAR2 IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE text_out(p_id NUMBER, p_text OUT VARCHAR2) IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE text_inout(p_text IN OUT VARCHAR2) IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION length_of(p_text VARCHAR2) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION ntext_of(p_id NUMBER) RETURN NVARCHAR2 IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION nlength_of(p_text NVARCHAR2) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE raw_inout(p_bytes IN OUT RAW) IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		sizes = PlsqlPackages.create(Sizes.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** {@code bytes} bytes in AL32UTF8, two-byte characters and a quote among them. */
	private static String text(int bytes) {
		String piece = "d'água ";
		StringBuilder text = new StringBuilder();
		while (text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 9 <= bytes) {
			text.append(piece);
		}
		while (text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length < bytes) {
			text.append('a');
		}
		return text.toString();
	}

	@Test
	@DisplayName("a stub returns and sets as an OUT a text of 32,767 bytes")
	void returns_at_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);
		String atLimit = text(LIMIT);
		when(mock.textOf(BigDecimal.ONE)).thenReturn(atLimit);
		doNothing().when(mock).textOut(eq(BigDecimal.ONE), out(atLimit));

		assertThat(sizes.textOf(BigDecimal.ONE)).isEqualTo(atLimit);
		PlsqlOut<String> text = new PlsqlOut<>();
		sizes.textOut(BigDecimal.ONE, text);
		assertThat(text.get()).isEqualTo(atLimit);
	}

	@Test
	@DisplayName("a stub's IN OUT of 32,767 bytes, sent and set, where the driver sends a CLOB")
	void in_out_at_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);
		doNothing().when(mock).textInOut(out(text(LIMIT)));

		PlsqlOut<String> text = PlsqlOut.of(text(LIMIT));
		sizes.textInOut(text);
		assertThat(text.get()).isEqualTo(text(LIMIT));

		doNothing().when(mock).rawInOut(out(new byte[] { 7 }));
		PlsqlOut<byte[]> bytes = PlsqlOut.of(new byte[LIMIT]);
		sizes.rawInOut(bytes);
		assertThat(bytes.get()).containsExactly(7);
	}

	@Test
	@DisplayName("an argument of 32,767 bytes matched by a stub and checked by a verify")
	void matches_at_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);
		when(mock.lengthOf(text(LIMIT))).thenReturn(BigDecimal.ONE);

		assertThat(sizes.lengthOf(text(LIMIT))).isEqualByComparingTo("1");
		verify(mock).lengthOf(text(LIMIT));
	}

	@Test
	@DisplayName("an NVARCHAR2 of 16,383 characters of three bytes, returned and matched")
	void national_text() {
		Sizes mock = mocks.mock(Sizes.class);
		String wide = "中".repeat(16_383);
		when(mock.ntextOf(BigDecimal.ONE)).thenReturn(wide);
		when(mock.nlengthOf(wide)).thenReturn(BigDecimal.TEN);

		assertThat(sizes.ntextOf(BigDecimal.ONE)).isEqualTo(wide);
		assertThat(sizes.nlengthOf(wide)).isEqualByComparingTo("10");
		verify(mock).nlengthOf(wide);
	}
}
