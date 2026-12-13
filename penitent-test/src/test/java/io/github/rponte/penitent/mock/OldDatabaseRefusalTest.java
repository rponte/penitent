package io.github.rponte.penitent.mock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * The mocks refuse a database older than 12.1 as they begin (#450), as they refuse an older driver (#400): Oracle 11.2
 * has none of the views a package's types are read from, as Oracle documents, which the mocks describe a routine
 * with. Its editions, of types too, are there; that the mocks write {@code ENABLE EDITIONS FOR}, of 12.1, is #454. The connections here are the database's, with a database's
 * version of 11.2 in their metadata.
 */
class OldDatabaseRefusalTest {

	@Test
	@DisplayName("begin refused before it creates the test's edition, naming the database's version")
	void begin() {
		PlsqlMocks mocks = PlsqlMocks.on(PlsqlMocks.wrap(OtherVersions.reporting(TestDatabase.pool(),
				Map.of("getDatabaseMajorVersion", 11, "getDatabaseMinorVersion", 2))));

		assertThatThrownBy(mocks::begin).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("Penitent needs Oracle Database 12.1 or later, and the connection's is 11.2:");
	}
}
