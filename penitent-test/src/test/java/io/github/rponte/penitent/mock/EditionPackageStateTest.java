package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackages;

/**
 * A session the pool keeps from one test to the next, which called a package that keeps state, {@code FREIGHTS}, in
 * the first test's edition (#388). On Oracle 12.2, its next call of the package, in the next test's edition or in the
 * default one, failed with {@code ORA-04068}, though Oracle documents that a session's change of edition discards the
 * state of its editionable packages: the stubs made before the test acts, as the documentation asks, did not avoid it.
 */
class EditionPackageStateTest {

	@Test
	@DisplayName("a pooled session calls a package that keeps state in one test's edition, then in the next one's and"
			+ " in the default edition, without ORA-04068")
	void package_state_across_tests() {
		TestDatabase.pool();
		// one session, so that each test gets the one the previous test used
		try (HikariDataSource one = TestDatabase.newPool(OracleUnderTest.USER)) {
			one.setMaximumPoolSize(1);
			DataSource wrapped = PlsqlMocks.wrap(one);
			for (int test = 1; test <= 3; test++) {
				PlsqlMocks mocks = PlsqlMocks.on(wrapped);
				mocks.begin();
				try {
					PlsqlMocksTest.Freights freights = mocks.mock(PlsqlMocksTest.Freights.class);
					when(freights.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

					assertThat(PlsqlPackages.create(PlsqlMocksTest.Checkout.class, wrapped).total("SP", "CE"))
							.as("test %d, in its edition", test).isEqualByComparingTo("124.90");
				} finally {
					mocks.end();
				}
				assertThat(PlsqlPackages.create(PlsqlMocksTest.Checkout.class, one).total("SP", "CE"))
						.as("after test %d, in the default edition", test).isNotEqualByComparingTo("124.90");
			}
		}
	}
}
