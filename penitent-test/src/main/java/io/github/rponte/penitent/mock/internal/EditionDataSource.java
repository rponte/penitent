package io.github.rponte.penitent.mock.internal;

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import javax.sql.DataSource;

/**
 * The application's {@code DataSource} in tests: while a test runs, each connection it hands out enters the test's
 * edition, and goes back to the database's default edition when it is closed, so the pool never keeps a session in
 * an edition that is about to be dropped. With no test running, it hands out the connections as they are.
 *
 * <p>The statements of those connections say why a call failed with {@code ORA-04068} when the mocks recompiled the
 * package in this test (#57): see {@link #explained}.
 */
public final class EditionDataSource implements DataSource {

	private final DataSource target;
	private volatile String edition;
	private volatile String defaultEdition;
	private volatile RowTypes rowTypes;
	private volatile boolean resetsPackageState;
	/** The packages the mocks recompiled in this test, as {@code SCHEMA.NAME}, and what recompiled each, the last. */
	private final Map<String, String> recompiled = new ConcurrentHashMap<>();

	public EditionDataSource(DataSource target) {
		this.target = target;
	}

	/** The {@code DataSource} wrapped: its connections are always in the default edition. */
	public DataSource target() {
		return target;
	}

	/**
	 * The edition connections enter from now on, or {@code null} for none, and the names of the {@code %ROWTYPE}
	 * records there, which each such connection answers to {@code unwrap(RowTypes.class)}.
	 *
	 * <p>{@code resetsPackageState}, before 18c (#388): after each change of edition, the session's package state is
	 * reset. Oracle documents that the change discards the state of the editionable packages, but on 12.2 a session
	 * that called a package keeping state in one test's edition failed its next call of it, in the next test's edition
	 * or in the default one, with {@code ORA-04068}, the stubs made before the test acted. It failed once, a retry
	 * passing, and only in the first minute or so after the database opened, as when a test suite starts its own
	 * container: measured on 12.2.0.1, without the library, it never failed later, nor on 26ai. {@code RESET_PACKAGE}
	 * resets every package's state, the database's own included, as {@code DBMS_OUTPUT}'s buffer: state that would
	 * otherwise cross from one test to another through the pool. {@code MODIFY_PACKAGE_STATE(REINITIALIZE)} also
	 * prevents it, resetting the same packages. One more round trip each time, as {@code ALTER SESSION SET EDITION}
	 * cannot run in PL/SQL.
	 */
	public void enter(String edition, String defaultEdition, RowTypes rowTypes, boolean resetsPackageState) {
		recompiled.clear();
		this.defaultEdition = defaultEdition;
		this.rowTypes = rowTypes;
		this.resetsPackageState = resetsPackageState;
		this.edition = edition;
	}

	/**
	 * Says that the mocks recompiled {@code pkg}, {@code SCHEMA.NAME}, in this test, for {@code reason}, such as "the
	 * stub of SHOP.BATCH.QUOTE": a session that used it before fails its next call there once (see {@link #explained}).
	 */
	public void recompiled(String pkg, String reason) {
		recompiled.put(pkg, reason);
	}

	@Override
	public Connection getConnection() throws SQLException {
		return inEdition(target.getConnection());
	}

	@Override
	public Connection getConnection(String username, String password) throws SQLException {
		return inEdition(target.getConnection(username, password));
	}

	private Connection inEdition(Connection connection) throws SQLException {
		String current = edition;
		if (current == null) {
			return connection;
		}
		String back = defaultEdition;
		RowTypes types = rowTypes;
		boolean resets = resetsPackageState;
		try {
			changeEdition(connection, current, resets);
		} catch (SQLException e) {
			connection.close();
			throw e;
		}
		return (Connection) Proxy.newProxyInstance(EditionDataSource.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> {
					// local, with no trip to the database: the core asks it of every record it binds
					if (method.getName().equals("isWrapperFor") && args[0] == RowTypes.class) {
						return true;
					}
					if (method.getName().equals("unwrap") && args[0] == RowTypes.class) {
						return types;
					}
					if (method.getName().equals("close") && !connection.isClosed()) {
						// ALTER SESSION SET EDITION has to start a transaction: whatever is pending ends first
						if (!connection.getAutoCommit()) {
							connection.rollback();
						}
						changeEdition(connection, back, resets);
					}
					Object result;
					try {
						result = method.invoke(connection, args);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
					// a statement of the connection: so that its failures can be explained
					return result instanceof Statement statement && method.getReturnType().isInterface()
							&& Statement.class.isAssignableFrom(method.getReturnType())
									? explaining(statement, method.getReturnType(), (Connection) proxy)
									: result;
				});
	}

	/** Puts {@code connection}'s session in {@code edition}, and resets its package state when {@code resets}. */
	private static void changeEdition(Connection connection, String edition, boolean resets) throws SQLException {
		execute(connection, "ALTER SESSION SET EDITION = " + edition);
		if (resets) {
			execute(connection, "BEGIN SYS.DBMS_SESSION.RESET_PACKAGE; END;");
		}
	}

	/**
	 * {@code statement}, as {@code type}, whose failures {@link #explained} says why, and whose connection is
	 * {@code connection}, the one in the edition that made it.
	 */
	private Object explaining(Statement statement, Class<?> type, Connection connection) {
		return Proxy.newProxyInstance(EditionDataSource.class.getClassLoader(), new Class<?>[] { type },
				(proxy, method, args) -> {
					if (method.getName().equals("getConnection") && method.getParameterCount() == 0) {
						return connection;
					}
					try {
						return method.invoke(statement, args);
					} catch (InvocationTargetException e) {
						throw e.getCause() instanceof SQLException failure ? explained(failure, recompiled) : e.getCause();
					}
				});
	}

	/** The package body or spec whose state {@code ORA-04068} discarded, which {@code ORA-04061} names. */
	private static final Pattern DISCARDED = Pattern.compile("ORA-0406[15]: [^\"\n]*\"([^\"]+)\"");

	/** {@code ORA-04068: existing state of packages has been discarded}. */
	private static final int DISCARDED_STATE = 4068;

	/**
	 * {@code failure}, saying why, if it is {@code ORA-04068} for a package the mocks recompiled in this test: a stub
	 * made, or a script applied, after the session used the package, which has state, and Oracle discards that state in
	 * every session that used it, so the next call there fails once (#57). The mocks do not run the call again, which
	 * would hide the state lost from a test that relies on it. The code, the SQL state and the original, as the cause,
	 * are kept; anything else goes through as it was.
	 */
	static SQLException explained(SQLException failure, Map<String, String> recompiled) {
		if (failure.getErrorCode() != DISCARDED_STATE || recompiled.isEmpty() || failure.getMessage() == null) {
			return failure;
		}
		java.util.regex.Matcher named = DISCARDED.matcher(failure.getMessage());
		while (named.find()) {
			String reason = recompiled.get(named.group(1));
			if (reason != null) {
				return new SQLException("ORA-04068: existing state of packages has been discarded, because the mocks"
						+ " recompiled " + named.group(1) + " in this test, for " + reason + ", after this session had"
						+ " used it. Oracle discards the state of a package whose body is recompiled in every session that"
						+ " used it, so the call fails once, and the package starts over in this session. Make the stubs,"
						+ " and apply the scripts, before the test acts (see \"Good to know about stubs\" in Testing)."
						+ " Oracle's error:\n" + failure.getMessage(), failure.getSQLState(), failure.getErrorCode(),
						failure);
			}
		}
		return failure;
	}

	static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}

	@Override
	public PrintWriter getLogWriter() throws SQLException {
		return target.getLogWriter();
	}

	@Override
	public void setLogWriter(PrintWriter out) throws SQLException {
		target.setLogWriter(out);
	}

	@Override
	public void setLoginTimeout(int seconds) throws SQLException {
		target.setLoginTimeout(seconds);
	}

	@Override
	public int getLoginTimeout() throws SQLException {
		return target.getLoginTimeout();
	}

	@Override
	public Logger getParentLogger() throws SQLFeatureNotSupportedException {
		return target.getParentLogger();
	}

	@Override
	public <T> T unwrap(Class<T> type) throws SQLException {
		return type.isInstance(this) ? type.cast(this) : target.unwrap(type);
	}

	@Override
	public boolean isWrapperFor(Class<?> type) throws SQLException {
		return type.isInstance(this) || target.isWrapperFor(type);
	}
}
