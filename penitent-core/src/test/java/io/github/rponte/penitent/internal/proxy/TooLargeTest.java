package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlFailure;

/**
 * The driver's {@code ORA-17072}, explained with its code, state and cause kept (#431): since #458 the library refuses
 * every value it can count before the call, so a database no longer gives a case, and this is checked alone. Drivers
 * 19 and 21 leave "ORA-17072" out of the message, 23 writes it: only the code tells it.
 */
class TooLargeTest {

	@Test
	@DisplayName("ORA-17072 keeps its code, state and cause, and says what it means")
	void explained() {
		SQLException driver = new SQLException("Inserted value too large for column: \"abcd\"", "99999", 17072);
		PlsqlFailure explained = RoutineInvocationHandler
				.tooLarge(new PlsqlFailure("{call p(?)}", driver, PlsqlFailure.Phase.EXECUTION));

		assertThat(explained.cause().getErrorCode()).isEqualTo(RoutineInvocationHandler.TOO_LARGE);
		assertThat(explained.cause().getSQLState()).isEqualTo("99999");
		assertThat(explained.cause().getCause()).isSameAs(driver);
		assertThat(explained.sql()).isEqualTo("{call p(?)}");
		assertThat(explained.phase()).isEqualTo(PlsqlFailure.Phase.EXECUTION);
		assertThat(explained.cause().getMessage()).isEqualTo("Inserted value too large for column: \"abcd\"\nThe driver"
				+ " refused a value longer than the type it goes to declares, counted in bytes in the database's"
				+ " character set. Shorten it in Java, as the routine expects, or declare the type longer.");
	}
}
