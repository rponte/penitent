package io.github.rponte.penitent.benchmarks;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;

import javax.sql.DataSource;

/**
 * Oracle's own connections while the proxies describe their routines and check their types, then the fake driver's:
 * the dictionary is read, and cached, against a real database, and the calls measured touch none.
 */
final class SwitchableDataSource implements DataSource {

	private final DataSource real;
	private volatile FakeJdbc fake;

	SwitchableDataSource(DataSource real) {
		this.real = real;
	}

	void useFake(FakeJdbc fake) {
		this.fake = fake;
	}

	@Override
	public Connection getConnection() throws SQLException {
		FakeJdbc current = fake;
		return current != null ? current.connection() : real.getConnection();
	}

	@Override
	public Connection getConnection(String username, String password) throws SQLException {
		throw new SQLFeatureNotSupportedException("the benchmarks use the DataSource's own user");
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
	public <T> T unwrap(Class<T> type) throws SQLException {
		throw new SQLException("not a wrapper");
	}

	@Override
	public boolean isWrapperFor(Class<?> type) {
		return false;
	}
}
