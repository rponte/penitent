package io.github.rponte.penitent.integration;

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Map;
import java.util.logging.Logger;

import javax.sql.DataSource;

/**
 * Connections of a real database whose metadata answers some methods with other values, as a pool of another driver
 * or another database would: for the refusals of a driver (#400) or a database (#450) older than the library's
 * minimum, without either.
 */
final class OtherVersions {

	private OtherVersions() {
	}

	/** {@code connection}, whose metadata answers each method of {@code answers} with its value. */
	static Connection reporting(Connection connection, Map<String, Object> answers) throws SQLException {
		DatabaseMetaData real = connection.getMetaData();
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(OtherVersions.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> answers.containsKey(method.getName())
						? answers.get(method.getName())
						: forward(method, real, args));
		return (Connection) Proxy.newProxyInstance(OtherVersions.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> method.getName().equals("getMetaData")
						? metadata
						: forward(method, connection, args));
	}

	/** {@code dataSource}'s connections, each as {@link #reporting(Connection, Map)} has it. */
	static DataSource reporting(DataSource dataSource, Map<String, Object> answers) {
		return new DataSource() {
			@Override
			public Connection getConnection() throws SQLException {
				return reporting(dataSource.getConnection(), answers);
			}

			@Override
			public Connection getConnection(String user, String password) throws SQLException {
				return reporting(dataSource.getConnection(user, password), answers);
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

	private static Object forward(Method method, Object target, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}
}
