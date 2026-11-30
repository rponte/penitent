package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.TimeZone;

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
 * A stub's {@code java.sql.Date} and time of day follow the rules a call follows (#204): a {@code java.sql.Date} by its
 * date, written as the stub's value and matched as an argument, without the JVM's time zone; a time of day refused
 * when the stub is made. With the JVM in São Paulo, where 2018-11-04 has no midnight.
 */
class StubTimeTypesTest {

	@PlsqlPackage("STT_PKG")
	interface Dates {
		@PlsqlRoutine("DAY")
		java.sql.Date day();

		@PlsqlRoutine("DAY")
		LocalTime time();

		@PlsqlRoutine("TAKES")
		BigDecimal takes(java.sql.Date pDay);

		@PlsqlRoutine("TAKES")
		BigDecimal takesLocalDate(LocalDate pDay);

		@PlsqlRoutine("TAKES_TS")
		BigDecimal takesLocalDateTime(java.time.LocalDateTime pAt);
	}

	/** PL/SQL calling the stubbed function, reading what it returns. */
	interface FromPlsql {
		@PlsqlBlock("begin :result := NVL(TO_CHAR(stt_pkg.day, 'YYYY-MM-DD HH24:MI:SS'), 'NULL'); end;")
		String day();
	}

	private static TimeZone original;
	private static HikariDataSource pool;
	private static DataSource dataSource;
	private static java.sql.Date noMidnight;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE stt_pkg AS FUNCTION day RETURN DATE; FUNCTION takes(p_day DATE) RETURN NUMBER;"
						+ " FUNCTION takes_ts(p_at TIMESTAMP) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY stt_pkg AS FUNCTION day RETURN DATE IS BEGIN RETURN SYSDATE; END;"
						+ " FUNCTION takes(p_day DATE) RETURN NUMBER IS BEGIN RETURN 0; END;"
						+ " FUNCTION takes_ts(p_at TIMESTAMP) RETURN NUMBER IS BEGIN RETURN 0; END; END;");
		original = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
		noMidnight = java.sql.Date.valueOf("2018-11-04");
		pool = TestDatabase.newPool(OracleUnderTest.USER);
		dataSource = PlsqlMocks.wrap(pool);
	}

	@AfterAll
	static void stop() {
		pool.close();
		TimeZone.setDefault(original);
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
	@DisplayName("a stub's java.sql.Date for a DATE function: its date at midnight, read the same by PL/SQL and by Java")
	void a_stubbed_sql_date() {
		when(mocks.mock(Dates.class).day()).thenReturn(noMidnight);

		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).day()).isEqualTo("2018-11-04 00:00:00");
		assertThat(PlsqlPackages.create(Dates.class, dataSource).day().toLocalDate()).isEqualTo(LocalDate.of(2018, 11, 4));
	}

	@Test
	@DisplayName("a stub of a DATE function declared as a LocalTime: refused when made, as a call is")
	void a_stubbed_time_of_day() {
		Dates mock = mocks.mock(Dates.class);

		assertThatThrownBy(() -> when(mock.time()).thenReturn(LocalTime.of(13, 45))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a DATE, and LocalTime is not a type Penitent carries");
	}

	@Test
	@DisplayName("a java.sql.Date as the argument a stub matches and a verify checks, by its date")
	void a_sql_date_matched() {
		Dates mock = mocks.mock(Dates.class);
		when(mock.takes(noMidnight)).thenReturn(BigDecimal.ONE);

		assertThat(PlsqlPackages.create(Dates.class, dataSource).takes(noMidnight)).isEqualByComparingTo("1");
		verify(mock).takes(noMidnight);
	}

	/**
	 * The value a verify expects is bound as the core binds a parameter, from its fields: drivers 19 and 21 took a
	 * LocalDate or a LocalDateTime through the JVM's zone, so that a day or a time it skips did not match (#204).
	 */
	@Test
	@DisplayName("a LocalDate and a LocalDateTime the JVM's zone skips, matched and verified, with every driver")
	void a_skipped_local_time_matched() {
		Dates mock = mocks.mock(Dates.class);
		LocalDate day = LocalDate.of(2018, 11, 4);
		java.time.LocalDateTime skipped = java.time.LocalDateTime.of(2018, 11, 4, 0, 30);
		when(mock.takesLocalDate(day)).thenReturn(BigDecimal.ONE);
		when(mock.takesLocalDateTime(skipped)).thenReturn(BigDecimal.TEN);

		Dates real = PlsqlPackages.create(Dates.class, dataSource);
		assertThat(real.takesLocalDate(day)).isEqualByComparingTo("1");
		assertThat(real.takesLocalDateTime(skipped)).isEqualByComparingTo("10");
		verify(mock).takesLocalDate(day);
		verify(mock).takesLocalDateTime(skipped);
	}
}
