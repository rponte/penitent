package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;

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

		@PlsqlRoutine("TXT_F")
		String text();

		@PlsqlRoutine("DTE_F")
		String date();

		@PlsqlRoutine("DS_F")
		String daySecond();

		@PlsqlRoutine("YM_F")
		String yearMonth();
	}

	@PlsqlPackage("STXC_PKG")
	interface AsTyped {
		@PlsqlRoutine("DTE_F")
		LocalDateTime dateTime();

		@PlsqlRoutine("NUM_F")
		BigDecimal number();

		@PlsqlRoutine("DS_F")
		Duration daySecond();

		@PlsqlRoutine("YM_F")
		Period yearMonth();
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

		@PlsqlBlock("begin :result := NVL(TO_CHAR(stxc_pkg.ds_f), 'NULL'); end;")
		String daySecond();

		@PlsqlBlock("begin :result := NVL(TO_CHAR(stxc_pkg.ym_f), 'NULL'); end;")
		String yearMonth();
	}

	private static HikariDataSource brazil;
	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE stxc_pkg AS FUNCTION num_f RETURN NUMBER; FUNCTION txt_f RETURN VARCHAR2;"
						+ " FUNCTION dte_f RETURN DATE; FUNCTION ds_f RETURN INTERVAL DAY TO SECOND;"
						+ " FUNCTION ym_f RETURN INTERVAL YEAR TO MONTH; END;",
				"CREATE OR REPLACE PACKAGE BODY stxc_pkg AS FUNCTION num_f RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION txt_f RETURN VARCHAR2 IS BEGIN RETURN 'real'; END;"
						+ " FUNCTION dte_f RETURN DATE IS BEGIN RETURN SYSDATE; END;"
						+ " FUNCTION ds_f RETURN INTERVAL DAY TO SECOND IS BEGIN RETURN NULL; END;"
						+ " FUNCTION ym_f RETURN INTERVAL YEAR TO MONTH IS BEGIN RETURN NULL; END; END;");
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

	// --- reading what a stub returns into a String, as a call reads it ---------------------------------------------

	@Test
	@DisplayName("a stubbed DATE read into a String: ISO 8601, its time kept, as a call reads it")
	void stubbed_date_read_as_text() {
		when(mocks.mock(AsTyped.class).dateTime()).thenReturn(LocalDateTime.of(2026, 11, 28, 13, 45, 7));

		assertThat(PlsqlPackages.create(AsText.class, dataSource).date()).isEqualTo("2026-11-28T13:45:07");
	}

	@Test
	@DisplayName("a stubbed NUMBER read into a String: its digits, as a call reads it")
	void stubbed_number_read_as_text() {
		when(mocks.mock(AsTyped.class).number()).thenReturn(new BigDecimal("0.0000001"));

		assertThat(PlsqlPackages.create(AsText.class, dataSource).number()).isEqualTo("0.0000001");
	}

	// --- a text for an INTERVAL function, as a call sends it --------------------------------------------------------

	@Test
	@DisplayName("Oracle's literal and ISO 8601 for an INTERVAL function: read in Java, as a call reads them")
	void interval_text_for_an_interval() {
		AsText mock = mocks.mock(AsText.class);
		when(mock.daySecond()).thenReturn("P1DT2H");
		when(mock.yearMonth()).thenReturn("01-02");

		FromPlsql plsql = PlsqlPackages.create(FromPlsql.class, dataSource);
		assertThat(plsql.daySecond()).isEqualTo("+01 02:00:00.000000");
		assertThat(plsql.yearMonth()).isEqualTo("+01-02");
	}

	@Test
	@DisplayName("a text Oracle would refuse or lose a part of, for an INTERVAL function: refused when made")
	void interval_text_refused() {
		AsText mock = mocks.mock(AsText.class);

		assertThatThrownBy(() -> when(mock.yearMonth()).thenReturn("P1Y2M3D")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is an INTERVAL YEAR(2) TO MONTH, and 'P1Y2M3D' has days");
		assertThatThrownBy(() -> when(mock.daySecond()).thenReturn("1 day")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is an INTERVAL DAY(2) TO SECOND(6), and '1 day' is not an interval");
		assertThatThrownBy(() -> when(mock.daySecond()).thenReturn("PT0.1234567S"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("7 digits");
	}

	// --- a Duration or a Period for an INTERVAL function, by its precision (#203) -----------------------------------

	@Test
	@DisplayName("a Period of 12 months or more for an INTERVAL function: a year and the months left, as a call sends it")
	void period_normalized() {
		when(mocks.mock(AsTyped.class).yearMonth()).thenReturn(Period.ofMonths(14));

		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).yearMonth()).isEqualTo("+01-02");
	}

	@Test
	@DisplayName("a Duration or a Period beyond the INTERVAL's precision: refused when made")
	void beyond_the_precision() {
		AsTyped mock = mocks.mock(AsTyped.class);

		assertThatThrownBy(() -> when(mock.daySecond()).thenReturn(Duration.ofDays(100)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("up to 99 days");
		assertThatThrownBy(() -> when(mock.daySecond()).thenReturn(Duration.ofNanos(123_456_789)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("9 digits");
		assertThatThrownBy(() -> when(mock.yearMonth()).thenReturn(Period.ofYears(100)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("up to 99 years");
	}

	// --- a text read into a date or a time, refused by its type (#199) ----------------------------------------------

	@Test
	@DisplayName("a stub of a VARCHAR2 function declared as a LocalDate: refused when made, as a call is")
	void stub_of_a_text_declared_as_a_date() {
		AsValues values = mocks.mock(AsValues.class);

		assertThatThrownBy(() -> when(values.date()).thenReturn(LocalDate.of(2026, 11, 28)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of PENITENT_IT_MOCKS.STXC_PKG.TXT_F is a VARCHAR2, and a LocalDate would"
						+ " be read from its text");
	}

	@Test
	@DisplayName("a stubbed VARCHAR2 function read into a LocalDate by a call: refused before the call, the stub's text"
			+ " untouched")
	void stubbed_text_read_as_a_date() {
		when(mocks.mock(AsText.class).text()).thenReturn("2026-11-28");

		assertThatThrownBy(() -> PlsqlPackages.create(AsValues.class, dataSource).date())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a VARCHAR2, and a LocalDate would be read from its text");
		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).text()).isEqualTo("[2026-11-28]");
	}
}
