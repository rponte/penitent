package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub's record with {@code NULL} in a field PL/SQL declares {@code NOT NULL} (#436), returned or matched, is refused
 * with the core's message: the routine under test would get a value PL/SQL itself never lets in, and a call could not
 * send it.
 */
class StubNotNullFieldTest {

	/** FREIGHT_NOT_NULL.OPTS_T, whose DELAY is NOT NULL. */
	record Opts(BigDecimal delay, String note) {
	}

	@PlsqlPackage("FREIGHT_NOT_NULL")
	interface NotNulls {
		Opts optsOf(String pUf);

		BigDecimal takesOpts(Opts pOpts);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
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
	@DisplayName("a stub's record with its NOT NULL field filled is returned, a NULL field that is not NOT NULL too")
	void filled() {
		NotNulls mock = mocks.mock(NotNulls.class);
		when(mock.optsOf("SP")).thenReturn(new Opts(BigDecimal.TEN, null));
		when(mock.takesOpts(new Opts(BigDecimal.ONE, "x"))).thenReturn(BigDecimal.ONE);

		NotNulls real = PlsqlPackages.create(NotNulls.class, dataSource);
		assertThat(real.optsOf("SP")).isEqualTo(new Opts(BigDecimal.TEN, null));
		assertThat(real.takesOpts(new Opts(BigDecimal.ONE, "x"))).isEqualByComparingTo("1");
	}

	@Test
	@DisplayName("NULL in the NOT NULL field, returned, returned as a null record, or matched: refused")
	void refused() {
		NotNulls mock = mocks.mock(NotNulls.class);
		assertThatThrownBy(() -> when(mock.optsOf("SP")).thenReturn(new Opts(null, "x")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("DELAY of ").hasMessageContaining("FREIGHT_NOT_NULL.OPTS_T is NOT NULL in PL/SQL,"
						+ " and Opts.delay is null");
		assertThatThrownBy(() -> when(mock.optsOf("CE")).thenReturn(null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value is null, which Penitent sends as a ")
				.hasMessageContaining("DELAY is NOT NULL");
		assertThatThrownBy(() -> when(mock.takesOpts(new Opts(null, "x"))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("DELAY of ");

		when(mock.takesOpts(any())).thenReturn(BigDecimal.TEN);
		assertThat(PlsqlPackages.create(NotNulls.class, dataSource).takesOpts(new Opts(BigDecimal.ONE, null)))
				.isEqualByComparingTo("10");
	}
}
