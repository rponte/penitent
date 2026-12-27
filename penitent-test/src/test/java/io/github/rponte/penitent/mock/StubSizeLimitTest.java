package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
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

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub at the size PL/SQL holds (#215): a text of 32,767 bytes returned, set as an {@code OUT} and an {@code IN OUT},
 * matched as an argument and verified; an {@code NVARCHAR2} of 16,383 characters of three bytes in the database's
 * character set, both ways; bytes of 16,383, the most a stub writes. The real routines fail. A byte beyond, refused as
 * a call refuses it (#605): a value the routine could not return or set, nor a call send.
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

	@Test
	@DisplayName("a text beyond 32,767 bytes, returned, set as an OUT or matched, refused as a call refuses it")
	void text_beyond_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);
		// one byte for each character in any character set, as WE8DEC counts an 'á' one byte, where AL32UTF8 counts two
		String beyond = "a".repeat(LIMIT + 1);

		assertThatThrownBy(() -> when(mock.textOf(BigDecimal.ONE)).thenReturn(beyond))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of ").hasMessageContaining("SSL_PKG.TEXT_OF is a VARCHAR2, which"
						+ " PL/SQL holds up to 32,767 bytes in the database's character set, and the value is 32,768:"
						+ " declare the function to return a CLOB");
		assertThatThrownBy(() -> doNothing().when(mock).textOut(eq(BigDecimal.ONE), out(beyond)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_TEXT of ").hasMessageContaining("SSL_PKG.TEXT_OUT is a VARCHAR2, which PL/SQL"
						+ " holds up to 32,767 bytes in the database's character set, and the value is 32,768: declare the"
						+ " parameter a CLOB");
		assertThatThrownBy(() -> when(mock.lengthOf(beyond)).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_TEXT of ").hasMessageContaining("SSL_PKG.LENGTH_OF is a VARCHAR2")
				.hasMessageContaining("and the value is 32,768: declare the parameter a CLOB");
	}

	@Test
	@DisplayName("an NVARCHAR2 beyond 32,767 bytes in the national character set, refused as a call refuses it")
	void national_text_beyond_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);
		String beyond = "中".repeat(16_384);

		assertThatThrownBy(() -> when(mock.ntextOf(BigDecimal.ONE)).thenReturn(beyond))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("SSL_PKG.NTEXT_OF is an NVARCHAR2, which PL/SQL holds up to 32,767 bytes in the"
						+ " national character set, and the value is 32,768: declare the function to return an NCLOB");
		assertThatThrownBy(() -> when(mock.nlengthOf(beyond)).thenReturn(BigDecimal.TEN))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_TEXT of ").hasMessageContaining("SSL_PKG.NLENGTH_OF is an NVARCHAR2")
				.hasMessageContaining("declare the parameter an NCLOB");
	}

	@Test
	@DisplayName("bytes beyond 32,767 set as a RAW's OUT, refused as a call refuses them, not as a literal too long")
	void bytes_beyond_the_limit() {
		Sizes mock = mocks.mock(Sizes.class);

		assertThatThrownBy(() -> doNothing().when(mock).rawInOut(out(new byte[LIMIT + 1])))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_BYTES of ").hasMessageContaining("SSL_PKG.RAW_INOUT is a RAW, which PL/SQL"
						+ " holds up to 32,767 bytes, and the value is 32,768: declare the parameter a BLOB");
	}
}
