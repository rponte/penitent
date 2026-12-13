package io.github.rponte.penitent.internal.driver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A driver older than 19, the library's minimum, refused (#400): measured with driver 12.2 on Oracle 12.2, it failed
 * on every cursor, every JSON value and the mocks' {@code verify}, and read an {@code INDEX BY} back as nulls without
 * an error. A database older than 12.1 refused too (#450): Oracle 11.2 has none of the views a package's types are
 * read from. Over fake connections here; {@code OldDriverRefusalTest} and {@code OldDatabaseRefusalTest} run them
 * against the database.
 */
class DriverProfileTest {

	/** A connection whose metadata names {@code major} and {@code version} as its driver's, and database 12.2. */
	private static Connection connection(int major, String version) {
		return connection(major, version, 12, 2);
	}

	/** A connection of driver 23, and database {@code databaseMajor}.{@code databaseMinor}. */
	private static Connection database(int databaseMajor, int databaseMinor) {
		return connection(23, "23.26.4.0.0", databaseMajor, databaseMinor);
	}

	private static Connection connection(int major, String version, int databaseMajor, int databaseMinor) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(DriverProfileTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getDriverMajorVersion" -> major;
					case "getDriverVersion" -> version;
					case "getDatabaseMajorVersion" -> databaseMajor;
					case "getDatabaseMinorVersion" -> databaseMinor;
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (Connection) Proxy.newProxyInstance(DriverProfileTest.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> {
					if (method.getName().equals("getMetaData")) {
						return metadata;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	@DisplayName("drivers 12.2 and 18 refused, naming the version found and the drivers to use")
	void older_than_19_refused() {
		assertThatThrownBy(() -> DriverProfile.requireSupported(connection(12, "12.2.0.1.0")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("Penitent needs the Oracle JDBC driver 19 or later, and the connection's is 12.2.0.1.0:"
						+ " an older driver fails on cursors, JSON and the mocks' verify, and reads an INDEX BY back as"
						+ " nulls. Use driver 19 or 21, as ojdbc8, ojdbc10 or ojdbc11, which Oracle lists for Database"
						+ " 12.1 and later, or driver 23, as ojdbc17, ojdbc11 or ojdbc8, for Database 19c and later");
		assertThatThrownBy(() -> DriverProfile.requireSupported(connection(18, "18.15.0.0.0")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("Penitent needs the Oracle JDBC driver 19 or later, and the connection's is"
						+ " 18.15.0.0.0:");
	}

	@Test
	@DisplayName("drivers 19, 21 and 23 taken")
	void from_19_taken() {
		for (int major : new int[] { 19, 21, 23 }) {
			assertThatCode(() -> DriverProfile.requireSupported(connection(major, major + ".0.0.0")))
					.doesNotThrowAnyException();
		}
	}

	@Test
	@DisplayName("the refusal of the driver on the classpath, which a proxy checks when it is created")
	void the_classpath_driver() {
		assertThat(DriverProfile.driverRefusal(12, "12.2.0.1.0", "the classpath's"))
				.startsWith("Penitent needs the Oracle JDBC driver 19 or later, and the classpath's is 12.2.0.1.0:");
		assertThat(DriverProfile.driverRefusal(19, "19.33.0.0.0", "the classpath's")).isNull();
		assertThatCode(DriverProfile::requireSupportedDriverOnTheClasspath).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a database older than 12.1 refused, naming its version and what is measured")
	void database_older_than_12_refused() {
		assertThatThrownBy(() -> DriverProfile.requireSupported(database(11, 2)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("Penitent needs Oracle Database 12.1 or later, and the connection's is 11.2: it has no"
						+ " ALL_PLSQL_TYPES, ALL_PLSQL_TYPE_ATTRS nor ALL_PLSQL_COLL_TYPES, which a package's types are"
						+ " read from. Oracle 12.2 and later are measured; Oracle Database 11.2 is not supported yet");
		assertThatThrownBy(() -> DriverProfile.requireSupported(database(10, 2)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("the connection's is 10.2:");
	}

	@Test
	@DisplayName("databases 12.1, not measured, and 12.2, 19, 21 and 23 taken")
	void database_from_12_taken() {
		for (int[] version : new int[][] { { 12, 1 }, { 12, 2 }, { 19, 0 }, { 21, 0 }, { 23, 0 } }) {
			assertThatCode(() -> DriverProfile.requireSupported(database(version[0], version[1])))
					.doesNotThrowAnyException();
		}
	}

	@Test
	@DisplayName("an older driver is named first, on an older database too")
	void driver_first() {
		assertThatThrownBy(() -> DriverProfile.requireSupported(connection(12, "12.2.0.1.0", 11, 2)))
				.hasMessageStartingWith("Penitent needs the Oracle JDBC driver 19 or later");
	}
}
