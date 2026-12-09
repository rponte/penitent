package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;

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

	/** {@code connection}, whose metadata names driver 12.2.0.1.0 and passes the rest through. */
	private static Connection olderDriver(Connection connection) throws SQLException {
		DatabaseMetaData real = connection.getMetaData();
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(OldDriverRefusalTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getDriverMajorVersion" -> 12;
					case "getDriverMinorVersion" -> 2;
					case "getDriverVersion" -> "12.2.0.1.0";
					default -> forward(method, real, args);
				});
		return (Connection) Proxy.newProxyInstance(OldDriverRefusalTest.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> method.getName().equals("getMetaData")
						? metadata
						: forward(method, connection, args));
	}

	private static Object forward(Method method, Object target, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}

	/** {@link #DATA_SOURCE}'s connections, each as {@link #olderDriver} has it. */
	private static final DataSource OLDER_DRIVER = new DataSource() {
		@Override
		public Connection getConnection() throws SQLException {
			return olderDriver(DATA_SOURCE.getConnection());
		}

		@Override
		public Connection getConnection(String user, String password) throws SQLException {
			return olderDriver(DATA_SOURCE.getConnection(user, password));
		}

		@Override
		public PrintWriter getLogWriter() {
			return null;
		}

		@Override
		public void setLogWriter(PrintWriter out) {
		}

		@Override
		public void setLoginTimeout(int seconds) {
		}

		@Override
		public int getLoginTimeout() {
			return 0;
		}

		@Override
		public Logger getParentLogger() throws SQLFeatureNotSupportedException {
			throw new SQLFeatureNotSupportedException();
		}

		@Override
		public <T> T unwrap(Class<T> iface) throws SQLException {
			throw new SQLException("not a wrapper");
		}

		@Override
		public boolean isWrapperFor(Class<?> iface) {
			return false;
		}
	};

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
