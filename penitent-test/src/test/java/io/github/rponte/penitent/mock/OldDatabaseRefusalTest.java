package io.github.rponte.penitent.mock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * The mocks refuse a database older than 11.2 as they begin (#450, #684), as they refuse an older driver (#400): 11.2
 * is the oldest the library is measured on, and 11.1 never was. The connections here are the database's, with a
 * database's version of 11.1 in their metadata.
 */
class OldDatabaseRefusalTest {

	@Test
	@DisplayName("begin refused before it creates the test's edition, naming the database's version")
	void begin() {
		PlsqlMocks mocks = PlsqlMocks.on(PlsqlMocks.wrap(OtherVersions.reporting(TestDatabase.pool(),
				Map.of("getDatabaseMajorVersion", 11, "getDatabaseMinorVersion", 1))));

		assertThatThrownBy(mocks::begin).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("Penitent needs Oracle Database 11.2 or later, and the connection's is 11.1:");
	}
}
