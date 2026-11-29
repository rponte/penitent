package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub whose value is of another kind than the routine's type follows the rules a call follows (#199): a numeric
 * text for a function returning a NUMBER written as a number, the same on every session, and what has no single
 * conversion refused when the stub is made, not converted when it runs by the session of whoever calls it. On a
 * Brazilian session, the one the measures found differ.
 */
class StubTextConversionsTest {

	@PlsqlPackage("STXC_PKG")
	interface AsText {
		@PlsqlRoutine("NUM_F")
		String number();

		@PlsqlRoutine("DTE_F")
		String date();
	}

	@PlsqlPackage("STXC_PKG")
	interface AsValues {
		@PlsqlRoutine("TXT_F")
		BigDecimal decimal();

		@PlsqlRoutine("TXT_F")
		Long integer();

		@PlsqlRoutine("TXT_F")
		LocalDate date();
	}

	/** PL/SQL calling the stubbed function, reading what it returns. */
	interface FromPlsql {
		@PlsqlBlock("begin :result := NVL(TO_CHAR(stxc_pkg.num_f, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,'''), 'NULL'); end;")
		String number();

		@PlsqlBlock("begin :result := '[' || stxc_pkg.txt_f || ']'; end;")
		String text();
	}

	private static HikariDataSource brazil;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE stxc_pkg AS FUNCTION num_f RETURN NUMBER; FUNCTION txt_f RETURN VARCHAR2;"
						+ " FUNCTION dte_f RETURN DATE; END;",
				"CREATE OR REPLACE PACKAGE BODY stxc_pkg AS FUNCTION num_f RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION txt_f RETURN VARCHAR2 IS BEGIN RETURN 'real'; END;"
						+ " FUNCTION dte_f RETURN DATE IS BEGIN RETURN SYSDATE; END; END;");
		brazil = TestDatabase.newPool(OracleUnderTest.USER);
		brazil.setConnectionInitSql("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL' NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE'");
		dataSource = PlsqlMocks.wrap(brazil);
	}

	@AfterAll
	static void stopPool() {
		brazil.close();
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a numeric text for a NUMBER function: written as a number, read the same by Java and by PL/SQL")
	void numeric_text_for_a_number() {
		when(mocks.mock(AsText.class).number()).thenReturn("1.5");

		assertThat(PlsqlPackages.create(AsText.class, dataSource).number()).isEqualTo("1.5");
		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).number()).isEqualTo("1.5");
	}

	@Test
	@DisplayName("a text that is not a number read the same way everywhere, for a NUMBER function: refused when made")
	void ambiguous_text_for_a_number() {
		AsText mock = mocks.mock(AsText.class);

		assertThatThrownBy(() -> when(mock.number()).thenReturn("1,5")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("'1,5'").hasMessageContaining("a point as the decimal separator");
	}

	@Test
	@DisplayName("an integer for a VARCHAR2 function: written as digits")
	void integer_for_text() {
		when(mocks.mock(AsValues.class).integer()).thenReturn(42L);

		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).text()).isEqualTo("[42]");
	}

	@Test
	@DisplayName("a decimal or a date for a VARCHAR2 function, a text for a DATE function: refused when made")
	void no_single_conversion() {
		AsValues values = mocks.mock(AsValues.class);
		AsText text = mocks.mock(AsText.class);

		assertThatThrownBy(() -> when(values.decimal()).thenReturn(new BigDecimal("1.5")))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("decimal separator");
		assertThatThrownBy(() -> when(values.date()).thenReturn(LocalDate.of(2026, 11, 28)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("DateTimeFormatter");
		assertThatThrownBy(() -> when(text.date()).thenReturn("28/11/2026"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("java.time");
	}
}
