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

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A stub of a routine with {@code LONG} and {@code LONG RAW}, Oracle's legacy types (#124): it returns them and sets
 * them as an {@code OUT}, up to the 32,760 bytes of a PL/SQL {@code LONG}, and matches and verifies a {@code LONG}
 * argument. PL/SQL calling the stub reads what it returns. The real routines fail.
 */
class StubLongTest {

	@PlsqlPackage("STL_PKG")
	interface Longs {
		@PlsqlRoutine("TEXT_OF") String textOf(BigDecimal pId);

		@PlsqlRoutine("BYTES_OF") byte[] bytesOf(BigDecimal pId);

		@PlsqlRoutine("TEXT_OUT") void textOut(BigDecimal pId, PlsqlOut<String> pText, PlsqlOut<byte[]> pBytes);

		@PlsqlRoutine("LENGTH_OF") BigDecimal lengthOf(String pText);
	}

	/** PL/SQL calling the stubbed function, reading the length of what it returns. */
	interface FromPlsql {
		@PlsqlBlock("DECLARE l LONG := stl_pkg.text_of(:id); BEGIN :result := LENGTH(l); END;")
		BigDecimal lengthFromPlsql(BigDecimal id);
	}

	private static final int LONG_VARIABLE_LIMIT = 32_760;

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Longs longs;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE stl_pkg AS FUNCTION text_of(p_id NUMBER) RETURN LONG;"
						+ " FUNCTION bytes_of(p_id NUMBER) RETURN LONG RAW;"
						+ " PROCEDURE text_out(p_id NUMBER, p_text OUT LONG, p_bytes OUT LONG RAW);"
						+ " FUNCTION length_of(p_text LONG) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY stl_pkg AS"
						+ " FUNCTION text_of(p_id NUMBER) RETURN LONG IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION bytes_of(p_id NUMBER) RETURN LONG RAW IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " PROCEDURE text_out(p_id NUMBER, p_text OUT LONG, p_bytes OUT LONG RAW) IS BEGIN"
						+ " RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION length_of(p_text LONG) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		longs = PlsqlPackages.create(Longs.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** A text of {@code length} characters, a quote and an accent among them. */
	private static String text(int length) {
		return "caixa d'água ".repeat(length / 13 + 1).substring(0, length);
	}

	@Test
	@DisplayName("a stub returns a LONG, short, above a literal's 8,000 characters, at a PL/SQL LONG's limit, and null")
	void returns_a_long() {
		Longs mock = mocks.mock(Longs.class);
		String atLimit = "a".repeat(LONG_VARIABLE_LIMIT);
		when(mock.textOf(BigDecimal.ONE)).thenReturn(text(10));
		when(mock.textOf(BigDecimal.valueOf(2))).thenReturn(text(20_000));
		when(mock.textOf(BigDecimal.TEN)).thenReturn(atLimit);
		when(mock.textOf(BigDecimal.ZERO)).thenReturn(null);

		assertThat(longs.textOf(BigDecimal.ONE)).isEqualTo(text(10));
		assertThat(longs.textOf(BigDecimal.valueOf(2))).isEqualTo(text(20_000));
		assertThat(longs.textOf(BigDecimal.TEN)).isEqualTo(atLimit);
		assertThat(longs.textOf(BigDecimal.ZERO)).isNull();
		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).lengthFromPlsql(BigDecimal.valueOf(2)))
				.isEqualByComparingTo("20000");
	}

	@Test
	@DisplayName("a stub returns a LONG RAW, up to the bytes one literal holds, and null")
	void returns_a_long_raw() {
		Longs mock = mocks.mock(Longs.class);
		byte[] large = new byte[16_383];
		large[0] = 1;
		large[large.length - 1] = (byte) 255;
		when(mock.bytesOf(BigDecimal.ONE)).thenReturn(new byte[] { 1, 2, (byte) 255 });
		when(mock.bytesOf(BigDecimal.valueOf(2))).thenReturn(large);
		when(mock.bytesOf(BigDecimal.ZERO)).thenReturn(null);

		assertThat(longs.bytesOf(BigDecimal.ONE)).containsExactly(1, 2, 255);
		assertThat(longs.bytesOf(BigDecimal.valueOf(2))).isEqualTo(large);
		assertThat(longs.bytesOf(BigDecimal.ZERO)).isNull();
	}

	@Test
	@DisplayName("a procedure's stub sets a LONG and a LONG RAW as OUT")
	void sets_outs() {
		Longs mock = mocks.mock(Longs.class);
		doNothing().when(mock).textOut(eq(BigDecimal.ONE), out(text(20_000)), out(new byte[] { 7, 8 }));

		PlsqlOut<String> text = new PlsqlOut<>();
		PlsqlOut<byte[]> bytes = new PlsqlOut<>();
		longs.textOut(BigDecimal.ONE, text, bytes);
		assertThat(text.get()).isEqualTo(text(20_000));
		assertThat(bytes.get()).containsExactly(7, 8);
	}

	@Test
	@DisplayName("a LONG argument matched by a stub and checked by a verify, above a literal's 8,000 characters")
	void matches_a_long() {
		Longs mock = mocks.mock(Longs.class);
		when(mock.lengthOf(text(20_000))).thenReturn(BigDecimal.ONE);
		when(mock.lengthOf("short")).thenReturn(BigDecimal.valueOf(2));

		assertThat(longs.lengthOf(text(20_000))).isEqualByComparingTo("1");
		assertThat(longs.lengthOf("short")).isEqualByComparingTo("2");
		verify(mock).lengthOf(text(20_000));
		verify(mock).lengthOf("short");
	}
}
