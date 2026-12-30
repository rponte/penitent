package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * {@code verify} reads back a recorded argument as its type, by a conversion ({@code TO_DATE}, {@code TO_TIMESTAMP},
 * an interval's, {@code TO_BINARY_DOUBLE}), and the table of the calls holds every routine's calls of the test, each
 * argument as its own type wrote it (#472). Oracle promises no order for the conditions of a {@code WHERE}: by the
 * table's statistics, the optimizer could convert before it kept the routine's calls, and so convert another routine's
 * argument, which raised {@code ORA-01840} on the 19c Autonomous Database, once. The query of the table now converts
 * nothing: Java takes the routine's own arguments out of its calls, and only those are converted (#707).
 */
class VerifyBesideOtherRoutinesTest {

	@PlsqlPackage("FREIGHT_ARGS")
	interface Args {
		BigDecimal takesText(String pValue);

		BigDecimal takesDate(LocalDate pValue);

		BigDecimal takesTs(LocalDateTime pValue);

		BigDecimal takesTstz(OffsetDateTime pValue);

		BigDecimal takesTsltz(Instant pValue);

		BigDecimal takesDays(Duration pValue);

		BigDecimal takesMonths(Period pValue);

		BigDecimal takesDouble(Double pValue);
	}

	private static final LocalDate DAY = LocalDate.of(2026, 11, 24);

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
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
	@DisplayName("a date, timestamps, intervals and a BINARY_DOUBLE are verified by value, with the calls of routines"
			+ " of other types in the same test")
	void each_conversion() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesText(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDate(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTs(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTstz(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesTsltz(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDays(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesMonths(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDouble(any())).thenReturn(BigDecimal.ONE);
		OffsetDateTime departs = OffsetDateTime.of(2026, 11, 24, 10, 30, 0, 0, ZoneOffset.ofHours(-3));

		// each routine's argument, as the recording writes it, is no value of any other's type
		args.takesText("SP");
		args.takesDouble(24.9);
		args.takesDate(DAY);
		args.takesDate(null);
		args.takesTs(DAY.atTime(10, 30));
		args.takesTstz(departs);
		args.takesTsltz(departs.toInstant());
		args.takesDays(Duration.ofHours(-30).plusMillis(250));
		args.takesMonths(Period.of(1, 2, 0));

		verify(mock).takesDate(DAY);
		verify(mock).takesDate(isNull());
		verify(mock, never()).takesDate(DAY.plusDays(1));
		verify(mock).takesTs(DAY.atTime(10, 30));
		verify(mock).takesTstz(departs);
		verify(mock).takesTsltz(departs.toInstant());
		verify(mock).takesDays(Duration.ofHours(-30).plusMillis(250));
		verify(mock).takesMonths(Period.of(1, 2, 0));
		verify(mock).takesDouble(24.9);
		verify(mock, never()).takesDouble(isNull());
	}

	@Test
	@DisplayName("the query of the table of the calls converts nothing: only the routine's own arguments are, taken out"
			+ " in Java, so no plan can convert another routine's (#707)")
	void conversion_first() throws SQLException {
		DataSource admin = TestDatabase.adminPool();
		assumeTrue(readsSql(admin), "needs an administrator who reads V$SQL");
		Args mock = mocks.mock(Args.class);
		when(mock.takesText(any())).thenReturn(BigDecimal.ONE);
		when(mock.takesDate(any())).thenReturn(BigDecimal.ONE);
		args.takesText("SP");
		args.takesDate(DAY);

		verify(mock).takesDate(DAY);

		List<String> queries = new ArrayList<>();
		try (Connection connection = admin.getConnection();
				PreparedStatement select = connection.prepareStatement("""
						SELECT sql_fulltext FROM v$sql
						 WHERE parsing_schema_name = ? AND sql_text LIKE 'SELECT % FROM PENITENT_MOCK_CALLS %'""")) {
			select.setString(1, OracleUnderTest.USER.toUpperCase(Locale.ROOT));
			try (ResultSet rs = select.executeQuery()) {
				while (rs.next()) {
					queries.add(rs.getString(1));
				}
			}
		}
		assertThat(queries).as("the queries of the table of the calls").isNotEmpty()
				.noneMatch(query -> query.contains("TO_DATE") || query.contains("JSON_VALUE"));
	}

	/** Whether the administrator reads V$SQL: the Autonomous Database may refuse it. */
	private static boolean readsSql(DataSource admin) {
		try (Connection connection = admin.getConnection(); Statement statement = connection.createStatement()) {
			statement.executeQuery("SELECT count(*) FROM v$sql WHERE rownum = 1").close();
			return true;
		} catch (SQLException e) {
			return false;
		}
	}
}
