package io.github.rponte.penitent.benchmarks;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.List;

import oracle.jdbc.OracleCallableStatement;
import oracle.jdbc.OracleConnection;
import oracle.jdbc.OracleResultSet;

/**
 * A driver that does nothing, as HikariCP measures its own cost (#160): a connection whose statements bind, run and
 * close without a database, and answer each output with a value given in advance. What a call costs against it is the
 * library's own work, and the fake's, which {@code CallBenchmark.jdbc} measures alone. Its objects implement Oracle's
 * interfaces, so that the library's {@code unwrap} finds them.
 */
final class FakeJdbc {

	/** The value of the output at {@code position} of a statement prepared for {@code sql}. */
	interface Answers {
		Object at(String sql, int position);
	}

	/** A cursor's column: its label and its type, as Oracle's metadata names them. */
	record Column(String label, int type, String typeName) {
	}

	private final Answers answers;
	private final int driver;
	private final Connection connection;

	/** Oracle's own connection, which builds a {@code Struct}, an {@code Array} or a LOB to send; or {@code null}. */
	private OracleConnection builder;

	/** A driver of version 23, the one the benchmarks build with. */
	FakeJdbc(Answers answers) {
		this(answers, 23);
	}

	/**
	 * Builds what a call sends of a composite type, an OBJECT's {@code Struct} or a collection's {@code Array}, with
	 * Oracle's own driver on {@code oracle}, as a call does: those objects hold the type's descriptor, which only the
	 * driver makes. Its statements still run on the fake.
	 */
	FakeJdbc buildingWith(Connection oracle) throws java.sql.SQLException {
		this.builder = oracle.unwrap(OracleConnection.class);
		return this;
	}

	/**
	 * A driver that reports {@code driver} as its major version, so that a call plans as it would on it: with 19, the
	 * carriers of Oracle's JSON type (#243). The database is 23ai's.
	 */
	FakeJdbc(Answers answers, int driver) {
		this.answers = answers;
		this.driver = driver;
		this.connection = proxy(OracleConnection.class, this::connection);
	}

	Connection connection() {
		return connection;
	}

	/** A cursor of {@code rows}, as a routine returns it: read once, then closed. */
	static ResultSet cursor(List<Column> columns, List<Object[]> rows) {
		ResultSetMetaData metadata = proxy(ResultSetMetaData.class, (self, method, args) -> switch (method.getName()) {
			case "getColumnCount" -> columns.size();
			case "getColumnLabel", "getColumnName" -> columns.get((Integer) args[0] - 1).label();
			case "getColumnType" -> columns.get((Integer) args[0] - 1).type();
			case "getColumnTypeName" -> columns.get((Integer) args[0] - 1).typeName();
			default -> defaultOf(method);
		});
		int[] row = { 0 };
		boolean[] wasNull = { false };
		return proxy(OracleResultSet.class, (self, method, args) -> switch (method.getName()) {
			case "next" -> ++row[0] <= rows.size();
			case "getMetaData" -> metadata;
			case "getObject" -> {
				Object value = rows.get(row[0] - 1)[(Integer) args[0] - 1];
				wasNull[0] = value == null;
				yield value;
			}
			case "wasNull" -> wasNull[0];
			case "unwrap" -> self;
			case "isWrapperFor" -> ((Class<?>) args[0]).isInstance(self);
			default -> defaultOf(method);
		});
	}

	private Object connection(Object self, Method method, Object[] args) throws Throwable {
		if (builder != null && method.getName().startsWith("create") && !method.getName().equals("createStatement")) {
			try {
				return method.invoke(builder, args);
			} catch (java.lang.reflect.InvocationTargetException e) {
				throw e.getCause();
			}
		}
		return switch (method.getName()) {
			case "prepareCall" -> statement((String) args[0]);
			case "getMetaData" -> metadata();
			case "getAutoCommit" -> true;
			case "isClosed" -> false;
			case "isValid" -> true;
			case "unwrap" -> self;
			case "isWrapperFor" -> ((Class<?>) args[0]).isInstance(self);
			default -> defaultOf(method);
		};
	}

	private DatabaseMetaData metadata() {
		return proxy(DatabaseMetaData.class, (self, method, args) -> switch (method.getName()) {
			case "getDriverMajorVersion" -> driver;
			case "getDatabaseMajorVersion" -> 23;
			case "getDatabaseMinorVersion" -> 26;
			case "getDriverVersion" -> driver == 23 ? "23.26.3.0.0" : driver + ".0.0.0.0";
			case "getDatabaseProductVersion" -> "Oracle AI Database 23.26.0.0.0";
			default -> defaultOf(method);
		});
	}

	private CallableStatement statement(String sql) {
		boolean[] wasNull = { false };
		return proxy(OracleCallableStatement.class, (self, method, args) -> switch (method.getName()) {
			case "execute" -> false;
			case "getObject", "getString" -> {
				Object value = answers.at(sql, (Integer) args[0]);
				wasNull[0] = value == null;
				yield value;
			}
			case "wasNull" -> wasNull[0];
			case "getConnection" -> connection;
			case "unwrap" -> self;
			case "isWrapperFor" -> ((Class<?>) args[0]).isInstance(self);
			default -> defaultOf(method);
		});
	}

	/** Every other method does nothing: a primitive's zero, {@code false} or {@code null}. */
	private static Object defaultOf(Method method) {
		Class<?> type = method.getReturnType();
		if (type == boolean.class) {
			return false;
		}
		// one return per type: a conditional expression of them would widen every one to a long or a double
		if (type == int.class) {
			return 0;
		}
		if (type == long.class) {
			return 0L;
		}
		if (type == short.class) {
			return (short) 0;
		}
		if (type == byte.class) {
			return (byte) 0;
		}
		if (type == double.class) {
			return 0d;
		}
		if (type == float.class) {
			return 0f;
		}
		if (type == char.class) {
			return '\0';
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, InvocationHandler handler) {
		return (T) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[] { type }, handler);
	}
}
