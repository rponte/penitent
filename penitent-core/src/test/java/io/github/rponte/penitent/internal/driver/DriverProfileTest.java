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
 * an error. Over fake connections here; {@code OldDriverRefusalTest} runs it against the database.
 */
class DriverProfileTest {

	/** A connection whose metadata names {@code major} and {@code version} as its driver's, and database 12. */
	private static Connection connection(int major, String version) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(DriverProfileTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getDriverMajorVersion" -> major;
					case "getDriverVersion" -> version;
					case "getDatabaseMajorVersion" -> 12;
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
		assertThatThrownBy(() -> DriverProfile.requireSupportedDriver(connection(12, "12.2.0.1.0")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("Penitent needs the Oracle JDBC driver 19 or later, and the connection's is 12.2.0.1.0:"
						+ " an older driver fails on cursors, JSON and the mocks' verify, and reads an INDEX BY back as"
						+ " nulls. Use driver 19 or 21, as ojdbc8, ojdbc10 or ojdbc11, which Oracle lists for Database"
						+ " 12.1 and later, or driver 23, as ojdbc17, ojdbc11 or ojdbc8, for Database 19c and later");
		assertThatThrownBy(() -> DriverProfile.requireSupportedDriver(connection(18, "18.15.0.0.0")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("Penitent needs the Oracle JDBC driver 19 or later, and the connection's is"
						+ " 18.15.0.0.0:");
	}

	@Test
	@DisplayName("drivers 19, 21 and 23 taken")
	void from_19_taken() {
		for (int major : new int[] { 19, 21, 23 }) {
			assertThatCode(() -> DriverProfile.requireSupportedDriver(connection(major, major + ".0.0.0")))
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
}
