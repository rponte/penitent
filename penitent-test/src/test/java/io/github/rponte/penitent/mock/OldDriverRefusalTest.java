package io.github.rponte.penitent.mock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;


import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * The mocks refuse a driver older than 19, the library's minimum, as they begin (#400): measured with driver 12.2 on
 * Oracle 12.2, every failed {@code verify}, and every {@code verify} of a composite, failed with
 * {@code NoClassDefFoundError}, as the recorded calls are read as JSON through {@code oracle.sql.json}, which that
 * driver does not have; and a stub's {@code INDEX BY} came back as nulls. The connections here are the database's,
 * with a driver's version of 12.2.0.1.0 in their metadata.
 */
class OldDriverRefusalTest {

	private static DataSource olderDriver(DataSource dataSource) {
		return OtherVersions.reporting(dataSource, java.util.Map.of("getDriverMajorVersion", 12, "getDriverMinorVersion",
				2, "getDriverVersion", "12.2.0.1.0"));
	}

	@Test
	@DisplayName("begin refused before it creates the test's edition, naming the driver's version and the drivers to use")
	void begin() {
		PlsqlMocks mocks = PlsqlMocks.on(PlsqlMocks.wrap(olderDriver(TestDatabase.pool())));

		assertThatThrownBy(mocks::begin).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("Penitent needs the Oracle JDBC driver 19 or later, and the connection's is"
						+ " 12.2.0.1.0:")
				.hasMessageContaining("driver 19 or 21");
	}
}
