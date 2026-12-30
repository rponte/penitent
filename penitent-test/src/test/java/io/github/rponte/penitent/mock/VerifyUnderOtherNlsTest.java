package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * {@code verify} matches each scalar by value in a session whose NLS is not the database's default: Brazil's, whose
 * decimal separator is a comma, and whose date and timestamp formats are its own. On 12.2, a decimal NUMBER read back
 * through {@code JSON_VALUE(... RETURNING NUMBER)} under a comma was {@code NULL}, and no call was counted (#716);
 * Java now takes the recorded text out, and the database reads it by fixed formats (#707).
 */
class VerifyUnderOtherNlsTest {

	@PlsqlPackage("VUON_PKG")
	interface Args {
		BigDecimal takesNumber(BigDecimal pValue);

		BigDecimal takesDate(LocalDate pValue);

		BigDecimal takesStamp(LocalDateTime pValue);

		BigDecimal takesZoned(OffsetDateTime pValue);

		BigDecimal takesDays(Duration pValue);

		BigDecimal takesMonths(Period pValue);

		BigDecimal takesDouble(Double pValue);
	}

	private static HikariDataSource brazil;
	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE vuon_pkg AS FUNCTION takes_number(p_value NUMBER) RETURN NUMBER;"
						+ " FUNCTION takes_date(p_value DATE) RETURN NUMBER;"
						+ " FUNCTION takes_stamp(p_value TIMESTAMP) RETURN NUMBER;"
						+ " FUNCTION takes_zoned(p_value TIMESTAMP WITH TIME ZONE) RETURN NUMBER;"
						+ " FUNCTION takes_days(p_value INTERVAL DAY TO SECOND) RETURN NUMBER;"
						+ " FUNCTION takes_months(p_value INTERVAL YEAR TO MONTH) RETURN NUMBER;"
						+ " FUNCTION takes_double(p_value BINARY_DOUBLE) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY vuon_pkg AS"
						+ " FUNCTION takes_number(p_value NUMBER) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_date(p_value DATE) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_stamp(p_value TIMESTAMP) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_zoned(p_value TIMESTAMP WITH TIME ZONE) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_days(p_value INTERVAL DAY TO SECOND) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_months(p_value INTERVAL YEAR TO MONTH) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_double(p_value BINARY_DOUBLE) RETURN NUMBER IS BEGIN RETURN 0; END; END;");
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
		args = PlsqlPackages.create(Args.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("decimal numbers, with a fraction and with an exponent, each counted once, under a comma (#716)")
	void decimal_numbers() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesNumber(any())).thenReturn(BigDecimal.ONE);
		BigDecimal[] values = { new BigDecimal("1.5"), new BigDecimal("-0.5"), new BigDecimal("1.25E+40"),
				new BigDecimal("1E-40"), new BigDecimal("123456789012345678901234567890.123456789"), BigDecimal.TEN };
		for (BigDecimal value : values) {
			args.takesNumber(value);
		}

		for (BigDecimal value : values) {
			verify(mock).takesNumber(value);
		}
		verify(mock, never()).takesNumber(new BigDecimal("1.25"));
	}

	@Test
	@DisplayName("a date, a timestamp, a time zone, both intervals and a BINARY_DOUBLE, each counted once")
	void other_scalars() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesDate(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesStamp(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesZoned(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDays(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesMonths(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDouble(any())).thenReturn(BigDecimal.ONE);
		LocalDate day = LocalDate.of(2026, 12, 30);
		LocalDateTime stamp = LocalDateTime.of(2026, 12, 30, 8, 9, 10, 123_456_000);
		OffsetDateTime zoned = OffsetDateTime.of(2026, 12, 30, 8, 9, 10, 500_000_000, ZoneOffset.ofHoursMinutes(-3, 0));
		Duration days = Duration.ofHours(-30).plusMillis(250);
		Period months = Period.of(1, 2, 0);
		args.takesDate(day);
		args.takesStamp(stamp);
		args.takesZoned(zoned);
		args.takesDays(days);
		args.takesMonths(months);
		args.takesDouble(0.1);

		verify(mock).takesDate(day);
		verify(mock).takesStamp(stamp);
		verify(mock).takesZoned(zoned);
		verify(mock).takesDays(days);
		verify(mock).takesMonths(months);
		verify(mock).takesDouble(0.1);
		verify(mock, never()).takesDouble(0.2);
	}
}
