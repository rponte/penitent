package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Period;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub of a method whose Java type the Oracle type does not take is refused as the call is (#507), with the same
 * message: the mock describes the routine as the application's proxy does.
 */
class StubTypeFamiliesTest {

	@PlsqlPackage("FREIGHT_ARGS")
	interface Args {
		BigDecimal takesDays(Period pValue);

		BigDecimal takesText(Duration pValue);

		BigDecimal takesDate(Integer pValue);
	}

	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@Test
	@DisplayName("a stub of a Period for an INTERVAL DAY TO SECOND, a Duration for a VARCHAR2, an Integer for a DATE")
	void refused() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Args mock = mocks.mock(Args.class);

			assertThatThrownBy(() -> when(mock.takesDays(Period.ofMonths(14))).thenReturn(BigDecimal.ONE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("P_VALUE", "INTERVAL DAY", "takes a Duration", "a Period is not one");
			assertThatThrownBy(() -> when(mock.takesText(Duration.ofSeconds(5))).thenReturn(BigDecimal.ONE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("P_VALUE", "a VARCHAR2", "a Duration is not one", "declare String");
			assertThatThrownBy(() -> when(mock.takesDate(42)).thenReturn(BigDecimal.ONE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("P_VALUE", "a DATE", "an Integer is not one");
		}
	}
}
