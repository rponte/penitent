package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A connection to a database older than 11.2 refused before anything runs on it (#450, #684), by a call, by
 * {@code validate} and through {@code PlsqlPackages.using}, as an older driver is (#400): 11.2 is the oldest the
 * library is measured on, and 11.1 never was. The connections here are the database's, with a database's version of
 * 11.1 in their metadata; 12.1, not measured, goes through.
 */
class OldDatabaseRefusalTest extends OracleIntegrationTest {

	private static final String REFUSAL = "Penitent needs Oracle Database 11.2 or later, and the connection's is 11.1:";

	private static final Map<String, Object> DATABASE_11_1 = Map.of("getDatabaseMajorVersion", 11,
			"getDatabaseMinorVersion", 1);

	@PlsqlSchema
	interface Standalone {
		int fixtureStandaloneFunction(int value);
	}

	private static final DataSource OLDER_DATABASE = OtherVersions.reporting(DATA_SOURCE, DATABASE_11_1);

	@Test
	@DisplayName("a call refused before it runs, naming the method, the database's version and the oldest measured")
	void call() {
		Standalone standalone = PlsqlPackages.create(Standalone.class, OLDER_DATABASE);

		assertThatThrownBy(() -> standalone.fixtureStandaloneFunction(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("fixtureStandaloneFunction(int): " + REFUSAL)
				.hasMessageContaining("Oracle Database 11.1 is not supported");
	}

	@Test
	@DisplayName("validate refused the same")
	void validate() {
		Standalone standalone = PlsqlPackages.create(Standalone.class, OLDER_DATABASE);

		assertThatThrownBy(() -> PlsqlPackages.validate(standalone)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(REFUSAL);
	}

	@Test
	@DisplayName("a proxy bound to the application's connection, through using, refused the same")
	void using() throws SQLException {
		Standalone standalone = PlsqlPackages.create(Standalone.class, DATA_SOURCE);
		try (Connection connection = OtherVersions.reporting(DATA_SOURCE.getConnection(), DATABASE_11_1)) {
			Standalone bound = PlsqlPackages.using(standalone, connection);

			assertThatThrownBy(() -> bound.fixtureStandaloneFunction(1)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining(REFUSAL);
		}
	}

	@Test
	@DisplayName("a database reporting 12.1, not measured, is called")
	void twelve_one_called() {
		DataSource twelveOne = OtherVersions.reporting(DATA_SOURCE, Map.of("getDatabaseMajorVersion", 12,
				"getDatabaseMinorVersion", 1));

		assertThat(PlsqlPackages.create(Standalone.class, twelveOne).fixtureStandaloneFunction(7)).isEqualTo(7);
	}
}
