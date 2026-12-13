package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A connection whose driver is older than 19, the library's minimum, refused before anything runs on it (#400), by a
 * call, by {@code validate} and through {@code PlsqlPackages.using}. Measured with driver 12.2 on Oracle 12.2, such a
 * driver failed on every cursor, every JSON value and the mocks' {@code verify}, and read an {@code INDEX BY} back as
 * nulls, without an error. The connections here are the database's, with a driver's version of 12.2.0.1.0 in their
 * metadata, as the application's pool would have it.
 */
class OldDriverRefusalTest extends OracleIntegrationTest {

	private static final String REFUSAL = "Penitent needs the Oracle JDBC driver 19 or later, and the connection's is"
			+ " 12.2.0.1.0:";

	@PlsqlSchema
	interface Standalone {
		int fixtureStandaloneFunction(int value);
	}

	private static final java.util.Map<String, Object> DRIVER_12_2 = java.util.Map.of("getDriverMajorVersion", 12,
			"getDriverMinorVersion", 2, "getDriverVersion", "12.2.0.1.0");

	/** {@code connection}, whose metadata names driver 12.2.0.1.0 and passes the rest through. */
	private static Connection olderDriver(Connection connection) throws SQLException {
		return OtherVersions.reporting(connection, DRIVER_12_2);
	}

	/** {@link #DATA_SOURCE}'s connections, each as {@link #olderDriver} has it. */
	private static final DataSource OLDER_DRIVER = OtherVersions.reporting(DATA_SOURCE, DRIVER_12_2);

	@Test
	@DisplayName("a call refused before it runs, naming the method, the driver's version and the drivers to use")
	void call() {
		Standalone standalone = PlsqlPackages.create(Standalone.class, OLDER_DRIVER);

		assertThatThrownBy(() -> standalone.fixtureStandaloneFunction(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("fixtureStandaloneFunction(int): " + REFUSAL)
				.hasMessageContaining("driver 19 or 21");
	}

	@Test
	@DisplayName("validate refused the same, once for the interface")
	void validate() {
		Standalone standalone = PlsqlPackages.create(Standalone.class, OLDER_DRIVER);

		assertThatThrownBy(() -> PlsqlPackages.validate(standalone)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(REFUSAL);
	}

	@Test
	@DisplayName("a proxy bound to the application's connection, through using, refused the same")
	void using() throws SQLException {
		Standalone standalone = PlsqlPackages.create(Standalone.class, DATA_SOURCE);
		try (Connection connection = olderDriver(DATA_SOURCE.getConnection())) {
			Standalone bound = PlsqlPackages.using(standalone, connection);

			assertThatThrownBy(() -> bound.fixtureStandaloneFunction(1)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining(REFUSAL);
		}
	}

	@Test
	@DisplayName("the same proxy's connections of driver 19 or later called, as the check is per connection")
	void supported_driver_called() {
		assertThat(PlsqlPackages.create(Standalone.class, DATA_SOURCE).fixtureStandaloneFunction(7)).isEqualTo(7);
	}
}
