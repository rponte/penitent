package io.github.rponte.penitent.mock;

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

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * The mocks refuse a driver older than 19, the library's minimum, as they begin (#400): measured with driver 12.2 on
 * Oracle 12.2, every failed {@code verify}, and every {@code verify} of a composite, failed with
 * {@code NoClassDefFoundError}, as the recorded calls are read as JSON through {@code oracle.sql.json}, which that
 * driver does not have; and a stub's {@code INDEX BY} came back as nulls. The connections here are the database's,
 * with a driver's version of 12.2.0.1.0 in their metadata.
 */
class OldDriverRefusalTest {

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

	private static DataSource olderDriver(DataSource dataSource) {
		return new DataSource() {
			@Override
			public Connection getConnection() throws SQLException {
				return olderDriver(dataSource.getConnection());
			}

			@Override
			public Connection getConnection(String user, String password) throws SQLException {
				return olderDriver(dataSource.getConnection(user, password));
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
