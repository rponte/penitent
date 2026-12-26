package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code SQLException} the driver reports while a composite's attribute is read, a nested object's or a collection's
 * (#628): the failure names the attribute and keeps the driver's exception as its cause, with its error code.
 */
class AttributeReadFailuresTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_COMPOSITES")
	interface Composites {
		CallLoggingTest.Customer echoCustomer(CallLoggingTest.Customer value);
	}

	private static final CallLoggingTest.Customer CUSTOMER = new CallLoggingTest.Customer(7L, "Ann", null, null, null,
			null, new CallLoggingTest.Address("Main", 1), List.of("nests"), List.of());

	private final FailingDriver driver = new FailingDriver(DATA_SOURCE);

	/**
	 * Calls once, then fails the read of {@code type} by {@code method} after the first {@code skip} such reads of
	 * the next call: the log's reads of the value received come first, and ignore a failure; a nested object's read
	 * is the fourth, after its parent's, and a collection attribute's the third.
	 */
	private Throwable readFailingAt(String type, String method, SQLException failure, int skip) {
		Composites composites = PlsqlPackages.create(Composites.class, driver.dataSource());
		composites.echoCustomer(CUSTOMER);
		driver.failReadingAt(type, method, failure, skip);
		Throwable thrown = catchThrowable(() -> composites.echoCustomer(CUSTOMER));
		assertThat(driver.fired()).as("the driver failed where the test meant it").isTrue();
		return thrown;
	}

	@Test
	@DisplayName("a nested object's attributes failing to be read: the attribute named, the SQLException its cause")
	void a_nested_object() {
		SQLException failure = new SQLException("ORA-17001: internal error", "99999", 17001);

		Throwable thrown = readFailingAt("Struct", "getAttributes", failure, 3);

		assertThat(thrown).isExactlyInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("failed to read attribute ADDRESS of")
				.hasMessageContaining("ORA-17001: internal error");
		assertThat(thrown.getCause()).isSameAs(failure);
	}

	@Test
	@DisplayName("a collection attribute's elements failing to be read: the attribute named, the SQLException its cause")
	void a_collection() {
		SQLException failure = new SQLException("ORA-17001: internal error", "99999", 17001);

		Throwable thrown = readFailingAt("Array", "getArray", failure, 2);

		assertThat(thrown).isExactlyInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("failed to read attribute NICKNAMES of")
				.hasMessageContaining("ORA-17001: internal error");
		assertThat(thrown.getCause()).isSameAs(failure);
	}
}
