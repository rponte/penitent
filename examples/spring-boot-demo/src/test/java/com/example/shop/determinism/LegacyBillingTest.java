package com.example.shop.determinism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 17, the rules that keep a call the same on every machine (#199, #206): {@link LegacyBilling} sends and reads
 * numbers and dates as text, and answers the same with the session's NLS settings changed, as on a machine whose JVM
 * runs in another locale. {@link SendingADate} and {@link ReadingADate}, the same routine without its format stated,
 * and {@link WithAYear} are refused before any call, saying what to state.
 *
 * <p>{@code @Transactional}, so that the session the test changes is the one the calls run on: Spring's transaction
 * holds the connection. Each test puts the session's settings back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Determinism: values converted in Java, one way, or refused before the call, whatever the session's NLS")
class LegacyBillingTest {

	@Autowired LegacyBilling billing;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	Map<String, Object> nls;

	@BeforeEach
	void the_sessions_settings() {
		nls = jdbc.queryForMap("SELECT"
				+ " (SELECT value FROM nls_session_parameters WHERE parameter = 'NLS_NUMERIC_CHARACTERS') AS numeric,"
				+ " (SELECT value FROM nls_session_parameters WHERE parameter = 'NLS_DATE_FORMAT') AS date_format"
				+ " FROM dual");
	}

	@AfterEach
	void put_them_back() {
		jdbc.execute("ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '" + nls.get("NUMERIC") + "'");
		jdbc.execute("ALTER SESSION SET NLS_DATE_FORMAT = '" + nls.get("DATE_FORMAT") + "'");
	}

	@Test
	@DisplayName("a numeric text, sent and read: the same with a comma as the session's decimal separator")
	void a_numeric_text() {
		// act
		aSessionInTheUnitedStates();
		String inTheUnitedStates = billing.totalWithFee("100.00", "2.5");
		aSessionInBrazil();
		String inBrazil = billing.totalWithFee("100.00", "2.5");

		// assert
		assertThat(inTheUnitedStates).isEqualTo("102.5");
		assertThat(inBrazil).isEqualTo("102.5");
	}

	@Test
	@DisplayName("the routine's own TO_CHAR still writes by the session: Penitent does not change it")
	void the_routines_own_conversion() {
		// act
		aSessionInTheUnitedStates();
		String inTheUnitedStates = billing.amountAsText(new BigDecimal("1.5"));
		aSessionInBrazil();
		String inBrazil = billing.amountAsText(new BigDecimal("1.5"));

		// assert
		assertThat(inTheUnitedStates).isEqualTo("1.5");
		assertThat(inBrazil).isEqualTo("1,5");
	}

	@Test
	@DisplayName("a text that is a number only on some sessions, as 1,5, is refused before the call")
	void a_text_read_differently_by_session() {
		// act, assert
		assertThatThrownBy(() -> billing.totalWithFee("1,5", "2"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("totalWithFee(String, String): P_AMOUNT of SHOP.LEGACY_BILLING_PKG.TOTAL_WITH_FEE"
						+ " is a NUMBER, and '1,5' is not a number read the same way on every session: write it with a"
						+ " point as the decimal separator and no group separator, as 1.5, or send a BigDecimal.");
	}

	@Test
	@DisplayName("a decimal for an integer is refused, not rounded by Oracle; an integer, as 3.00, is sent")
	void a_decimal_for_an_integer() {
		// act, assert
		assertThat(billing.installment(new BigDecimal("100"), new BigDecimal("3.00"))).isEqualByComparingTo("33.33");
		assertThatThrownBy(() -> billing.installment(new BigDecimal("100"), new BigDecimal("1.5")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("installment(BigDecimal, BigDecimal): P_COUNT of SHOP.LEGACY_BILLING_PKG.INSTALLMENT is a"
						+ " PLS_INTEGER, an integer, and 1.5 has a fraction, which Oracle would round, silently: send an"
						+ " integer, rounding it in Java as it is meant, as value.setScale(0, RoundingMode.HALF_UP)");
	}

	@Test
	@DisplayName("a DATE read into a String: ISO 8601, its time kept, whatever the session's date format")
	void a_date_read_into_a_string() {
		// arrange
		aSessionInBrazil();

		// act
		String due = billing.dueDate(LocalDate.of(2026, 11, 28), 30);

		// assert
		assertThat(due).isEqualTo("2026-12-28T00:00:00");
	}

	@Test
	@DisplayName("a date as the routine's own text, DD/MM/YYYY: through the converter that states the format")
	void the_converter_that_states_the_format() {
		// act
		LocalDate due = billing.dueDateText(LocalDate.of(2026, 11, 28), 30);

		// assert
		assertThat(due).isEqualTo(LocalDate.of(2026, 12, 28));
	}

	@Test
	@DisplayName("without the converter, a date sent to a text is refused by validate, before any call")
	void a_date_sent_to_a_text() {
		// arrange
		SendingADate sending = SpringPlsqlPackages.create(SendingADate.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(sending))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("dueDateText(LocalDate, int): P_ISSUED of SHOP.LEGACY_BILLING_PKG.DUE_DATE_TEXT is"
						+ " a VARCHAR2, and a LocalDate would be written in the session's date format, which comes from"
						+ " the JVM's locale, and which the routine may not expect: format it in Java and send a String,"
						+ " as value.format(DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter with"
						+ " @PlsqlConvert; or declare the parameter a DATE, if the routine is the application's");
	}

	@Test
	@DisplayName("without the converter, a text read into a date is refused by validate, whatever the text")
	void a_text_read_into_a_date() {
		// arrange
		ReadingADate reading = SpringPlsqlPackages.create(ReadingADate.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(reading))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("dueDateText(String, int): the return value of SHOP.LEGACY_BILLING_PKG.DUE_DATE_TEXT"
						+ " is a VARCHAR2, and a LocalDate would be read from its text by a format the text does not"
						+ " state, which only you know: declare a String and parse it in Java with that format, as"
						+ " LocalDate.parse(text, DateTimeFormatter.ofPattern(\"dd/MM/yyyy\")), or declare a converter"
						+ " with @PlsqlConvert; or declare the value a DATE, if the routine is the application's");
	}

	@Test
	@DisplayName("a type Penitent does not carry, as java.time.Year, is refused before the call, naming the converter")
	void a_type_without_a_converter() {
		// arrange
		WithAYear withAYear = SpringPlsqlPackages.create(WithAYear.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> withAYear.daysInYear(Year.of(2028)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("daysInYear(Year): P_YEAR of SHOP.LEGACY_BILLING_PKG.DAYS_IN_YEAR is a NUMBER, and Year is"
						+ " not a type Penitent carries: declare a converter, as PlsqlConverter<Year, BigDecimal>, with"
						+ " @PlsqlConvert or in a registry");
	}

	/** The session as a JVM in the United States' locale opens it: a point as the decimal separator. */
	private void aSessionInTheUnitedStates() {
		jdbc.execute("ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,'");
		jdbc.execute("ALTER SESSION SET NLS_DATE_FORMAT = 'DD-MON-RR'");
	}

	/** The session as a JVM in Brazil's locale opens it: a comma as the decimal separator, dates as DD/MM/RR. */
	private void aSessionInBrazil() {
		jdbc.execute("ALTER SESSION SET NLS_NUMERIC_CHARACTERS = ',.'");
		jdbc.execute("ALTER SESSION SET NLS_DATE_FORMAT = 'DD/MM/RR'");
	}

	/**
	 * The same routine without the format stated: a {@code LocalDate} sent to its {@code VARCHAR2}. Nested, so that the
	 * starter does not register it, and the application's validation at startup does not refuse it.
	 */
	@PlsqlPackage("LEGACY_BILLING_PKG")
	interface SendingADate {

		String dueDateText(LocalDate issued, int days);
	}

	/** And its {@code VARCHAR2} read into a {@code LocalDate}. */
	@PlsqlPackage("LEGACY_BILLING_PKG")
	interface ReadingADate {

		LocalDate dueDateText(String issued, int days);
	}

	/** A {@code java.time.Year} for the routine's {@code NUMBER}, without a converter. */
	@PlsqlPackage("LEGACY_BILLING_PKG")
	interface WithAYear {

		int daysInYear(Year year);
	}
}
