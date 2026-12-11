package io.github.rponte.penitent.mock;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

/**
 * The test pools wait for the listener (#418). After a burst of connections the listener refuses new ones with
 * ORA-12516 for a few seconds. A running Hikari pool tries again until its {@code connectionTimeout}, but a pool that
 * starts tries its first connection once, so a test that made a pool at that moment failed: {@link
 * TestDatabase#adminPool()} made one for each {@code prepare}.
 */
class TestPoolsTest {

	/** Refuses the first connections with ORA-12516, as the listener does after a burst, then hands out fakes. */
	private static final class RefusingListener implements DataSource {
		private final AtomicInteger attempts = new AtomicInteger();
		private final int refusals;

		RefusingListener(int refusals) {
			this.refusals = refusals;
		}

		@Override
		public Connection getConnection() throws SQLException {
			if (attempts.incrementAndGet() <= refusals) {
				throw new SQLException("ORA-12516: Cannot connect to database", "66000", 12516);
			}
			return (Connection) Proxy.newProxyInstance(TestPoolsTest.class.getClassLoader(),
					new Class<?>[] { Connection.class }, (proxy, method, args) -> switch (method.getName()) {
						case "isValid", "getAutoCommit" -> true;
						case "isReadOnly", "isClosed" -> false;
						case "getTransactionIsolation" -> Connection.TRANSACTION_READ_COMMITTED;
						case "getNetworkTimeout" -> 0;
						default -> null;
					});
		}

		@Override
		public Connection getConnection(String user, String password) throws SQLException {
			return getConnection();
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
		public Logger getParentLogger() {
			return Logger.getGlobal();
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

	@Test
	@DisplayName("a test pool that starts while the listener refuses connections waits for it, as a running pool does")
	void starts_waiting_for_the_listener() throws SQLException {
		TestDatabase.pool();
		RefusingListener listener = new RefusingListener(2);
		try (HikariDataSource pool = TestDatabase.newPool(OracleUnderTest.USER)) {
			pool.setDataSource(listener);
			try (Connection connection = pool.getConnection()) {
				assertThat(connection).isNotNull();
			}
		}
		assertThat(listener.attempts).hasValueGreaterThan(2);
	}

	@Test
	@DisplayName("the administrator's pool is one, kept for every prepare, not a pool started for each")
	void one_admin_pool() {
		assertThat(TestDatabase.adminPool()).isSameAs(TestDatabase.adminPool());
	}
}
