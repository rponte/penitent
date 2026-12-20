package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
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
 * A stub of a method that declares {@code Object} where Oracle has a value is refused as the call is (#441), with the
 * same message: the mock describes the routine as the application's proxy does.
 */
class StubObjectTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		@PlsqlRoutine("CALCULATE")
		Object calculate(String pOrigin, String pDestination);
	}

	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@Test
	@DisplayName("a stub of a return value declared Object is refused, naming the Oracle type and the type to declare")
	void return_value_as_object() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Freights mock = mocks.mock(Freights.class);

			assertThatThrownBy(() -> when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("99")))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("the return value", "NUMBER", "BigDecimal", "not Object");
		}
	}
}
