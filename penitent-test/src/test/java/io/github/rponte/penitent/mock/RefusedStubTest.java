package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A stub refused because the mocked body does not compile, here one raising an exception the package does not
 * declare, leaves the package as it was before it (#330): the earlier stubs and the real routines still answer. Each
 * test calls through one session of its own, opened after {@code begin}, so that what the session keeps of the
 * package is known.
 */
class RefusedStubTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);

		BigDecimal calculate(BigDecimal pWeight);
	}

	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	private static void refusedStub(Freights mock) {
		assertThatThrownBy(() -> when(mock.calculate("SP", "XX"))
				.thenRaise(PlsqlError.declared("FREIGHTS", "NO_SUCH_ERROR")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("does not compile");
	}

	@Test
	@DisplayName("a refused stub, the test's first: the real routines answer")
	void first_stub_refused() throws SQLException {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			try (Connection session = dataSource.getConnection()) {
				Freights inSession = PlsqlPackages.using(freights, session);

				refusedStub(mocks.mock(Freights.class));

				assertThat(inSession.calculate("SP", "XX")).isEqualByComparingTo("15");
				assertThat(inSession.calculate(BigDecimal.TEN)).isEqualByComparingTo("20");
			}
		}
	}

	@Test
	@DisplayName("a refused stub after another, in a session that used the package: its next call fails once with"
			+ " ORA-04068, as after any stub made then, and the earlier stub and the real routines answer")
	void refused_after_another_stub() throws SQLException {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			try (Connection session = dataSource.getConnection()) {
				Freights inSession = PlsqlPackages.using(freights, session);
				Freights mock = mocks.mock(Freights.class);
				when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("99"));
				assertThat(inSession.calculate("SP", "CE")).isEqualByComparingTo("99");

				refusedStub(mock);

				assertThatThrownBy(() -> inSession.calculate("SP", "CE")).hasMessageContaining("ORA-04068");
				assertThat(inSession.calculate("SP", "CE")).isEqualByComparingTo("99");
				assertThat(inSession.calculate(BigDecimal.TEN)).isEqualByComparingTo("20");
			}
		}
	}

	@Test
	@DisplayName("a refused stub that replaces another keeps the one it replaced")
	void refused_replacement() throws SQLException {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			try (Connection session = dataSource.getConnection()) {
				Freights inSession = PlsqlPackages.using(freights, session);
				PlsqlMocks.Stubbing<BigDecimal> stubbing = when(mocks.mock(Freights.class).calculate("SP", "CE"));
				stubbing.thenReturn(new BigDecimal("99"));

				assertThatThrownBy(() -> stubbing.thenRaise(PlsqlError.declared("FREIGHTS", "NO_SUCH_ERROR")))
						.isInstanceOf(IllegalStateException.class);

				assertThat(inSession.calculate("SP", "CE")).isEqualByComparingTo("99");
			}
		}
	}
}
