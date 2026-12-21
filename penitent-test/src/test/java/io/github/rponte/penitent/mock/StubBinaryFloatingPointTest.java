package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub's value, or an argument it matches, for a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}, is refused when
 * the type does not hold it, as the call is (#508), and goes as the value the type holds otherwise.
 */
class StubBinaryFloatingPointTest {

	static final long BEYOND_DOUBLE = (1L << 53) + 1;

	@PlsqlPackage("FREIGHT_TYPES")
	interface Types {
		@PlsqlRoutine("RATIO_OF")
		Long ratioAsLong(Long id);

		@PlsqlRoutine("RATIO_F")
		BigDecimal ratioAsDecimal(Long id);
	}

	@PlsqlPackage("FREIGHT_ARGS")
	interface Args {
		@PlsqlRoutine("TAKES_DOUBLE")
		BigDecimal takesLong(Long pValue);
	}

	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@Test
	@DisplayName("a stub's value the type does not hold is refused, and one it holds goes")
	void stub_values() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Types mock = mocks.mock(Types.class);

			assertThatThrownBy(() -> when(mock.ratioAsLong(1L)).thenReturn(BEYOND_DOUBLE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("a BINARY_DOUBLE", "does not hold 9007199254740993",
							"would get 9007199254740992 instead");
			assertThatThrownBy(() -> when(mock.ratioAsDecimal(1L)).thenReturn(new BigDecimal("1.23456789")))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("a BINARY_FLOAT", "would get 1.2345679 instead");

			when(mock.ratioAsLong(2L)).thenReturn(1L << 53);
			when(mock.ratioAsDecimal(2L)).thenReturn(new BigDecimal("0.5"));
			Types types = io.github.rponte.penitent.PlsqlPackages.create(Types.class, dataSource);
			assertThat(types.ratioAsLong(2L)).isEqualTo(1L << 53);
			assertThat(types.ratioAsDecimal(2L)).isEqualByComparingTo("0.5");
		}
	}

	@Test
	@DisplayName("an argument a stub matches, the type does not hold, is refused as the call is")
	void matched_arguments() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Args mock = mocks.mock(Args.class);

			assertThatThrownBy(() -> when(mock.takesLong(BEYOND_DOUBLE)).thenReturn(BigDecimal.ONE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("P_VALUE", "does not hold 9007199254740993");

			when(mock.takesLong(1L << 53)).thenReturn(BigDecimal.TEN);
			Args args = io.github.rponte.penitent.PlsqlPackages.create(Args.class, dataSource);
			assertThat(args.takesLong(1L << 53)).isEqualByComparingTo("10");
		}
	}
}
