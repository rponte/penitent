package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub of a method that sends a {@code Character} to a {@code RAW} is refused as the call is (#496), with the same
 * message: the mock describes the routine as the application's proxy does.
 */
class StubCharacterRawTest {

	@PlsqlPackage("FREIGHT_ARGS")
	interface Args {
		BigDecimal takesRaw(Character pValue);
	}

	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@Test
	@DisplayName("a stub of a Character for a RAW is refused, saying to declare a byte[]")
	void character_for_a_raw() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Args mock = mocks.mock(Args.class);

			assertThatThrownBy(() -> when(mock.takesRaw('b')).thenReturn(BigDecimal.ONE))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContainingAll("P_VALUE", "RAW", "a Character", "byte[]");
		}
	}
}
