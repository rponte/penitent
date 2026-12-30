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
 * an error. A database older than 11.2 refused too (#450, #684): 11.2 is the oldest measured, and 11.1 never was.
 * Over fake connections here; {@code OldDriverRefusalTest} and {@code OldDatabaseRefusalTest} run them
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
	@DisplayName("a database older than 11.2 refused, naming its version and the oldest measured")
	void database_older_than_11_2_refused() {
		assertThatThrownBy(() -> DriverProfile.requireSupported(database(11, 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("Penitent needs Oracle Database 11.2 or later, and the connection's is 11.1: Oracle 11.2 is the"
						+ " oldest the library is measured on, and Oracle Database 11.1 is not supported");
		assertThatThrownBy(() -> DriverProfile.requireSupported(database(10, 2)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("the connection's is 10.2:");
	}

	@Test
	@DisplayName("databases 11.2, 12.1, not measured, and 12.2, 19, 21 and 23 taken")
	void database_from_11_2_taken() {
		for (int[] version : new int[][] { { 11, 2 }, { 12, 1 }, { 12, 2 }, { 19, 0 }, { 21, 0 }, { 23, 0 } }) {
			assertThatCode(() -> DriverProfile.requireSupported(database(version[0], version[1])))
					.doesNotThrowAnyException();
		}
	}

	@Test
	@DisplayName("an older driver is named first, on an older database too")
	void driver_first() {
		assertThatThrownBy(() -> DriverProfile.requireSupported(connection(12, "12.2.0.1.0", 11, 1)))
				.hasMessageStartingWith("Penitent needs the Oracle JDBC driver 19 or later");
	}

	@Test
	@DisplayName("a PL/SQL BOOLEAN bound from 12c on, with every driver; on 11.2, a block's is refused with the way around")
	void plsql_boolean_from_12c() {
		for (int driver : new int[] { 19, 21, 23 }) {
			assertThat(new DriverProfile(driver, 11).bindsPlsqlBoolean()).isFalse();
			assertThat(new DriverProfile(driver, 12).bindsPlsqlBoolean()).isTrue();
			assertThat(new DriverProfile(driver, 18).bindsPlsqlBoolean()).isTrue();
			assertThat(new DriverProfile(driver, 23).bindsPlsqlBoolean()).isTrue();
		}
		assertThatCode(() -> new DriverProfile(23, 12).requirePlsqlBooleanBound("parameter flag"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> new DriverProfile(23, 11).requirePlsqlBooleanBound("parameter flag"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("parameter flag is a PL/SQL BOOLEAN, which Oracle binds from 12c on, and this"
						+ " database is Oracle 11: send it as a number, with @PlsqlBoolean(trueValue = \"1\", falseValue = \"0\")");
	}
}
