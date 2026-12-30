package io.github.rponte.penitent.internal.binding;

import java.sql.Array;
import java.sql.Connection;
import java.sql.SQLException;

import java.time.ZonedDateTime;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.driver.DriverBoundary;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import oracle.jdbc.OracleConnection;
import oracle.sql.ARRAY;

/**
 * Creates VARRAY / nested table instances.
 *
 * <p>Through {@code unwrap()}, not a cast: {@code oracle.sql.ArrayDescriptor} is pre-JDBC 4 API and
 * casts the connection straight to {@code OracleConnection}, so it breaks behind any DataSource that
 * wraps the connection. That was the case with HikariCP, whose {@code HikariProxyConnection} is not
 * an {@code OracleConnection}.
 */
public final class OracleArrays {

	private OracleArrays() {
	}

	/**
	 * A collection of {@code typeName} holding {@code values}: an array's elements, from index 0 for an
	 * {@code INDEX BY}, or a {@code Map<Integer, ?>}'s at its keys, which the driver keeps (#643), each element as the
	 * driver takes it.
	 */
	public static Array create(Connection connection, String typeName, Object values) throws SQLException {
		try {
			return connection.unwrap(OracleConnection.class).createOracleArray(typeName,
					values instanceof Object[] elements ? ScalarCodec.forComposite(elements) : forDriver(values));
		} catch (IllegalArgumentException | ClassCastException | DriverFailure e) {
			// the driver converts the elements right here: this is bad data, not a database failure. Behind the
			// boundary, any runtime exception of the driver comes marked (#147)
			Throwable driver = e instanceof DriverFailure marked ? marked.getCause() : e;
			throw new PlsqlMappingException("an element does not fit in " + typeName + ": " + driver.getMessage(),
					driver);
		}
	}

	/**
	 * An {@code INDEX BY}'s elements by their keys, in their order, as the driver gives them with
	 * {@code OracleArray.getJavaMap()} (#643): the same values as {@code getArray()}, which gives no keys.
	 */
	public static java.util.SortedMap<Integer, Object> keyed(Array array, Connection connection) throws SQLException {
		if (array instanceof LocalArray local && local.keys() != null) {
			// held by Penitent, read through lists on Oracle 11.2 (#679)
			Object[] keys = local.keys();
			Object[] elements = (Object[]) local.getArray();
			java.util.SortedMap<Integer, Object> keyed = new java.util.TreeMap<>();
			for (int i = 0; i < keys.length; i++) {
				keyed.put(((Number) keys[i]).intValue(), elements[i]);
			}
			return keyed;
		}
		java.util.Map<?, ?> map = DriverBoundary.guarded("OracleArray.getJavaMap", connection,
				() -> ((oracle.jdbc.OracleArray) DriverBoundary.real(array)).getJavaMap());
		java.util.SortedMap<Integer, Object> keyed = new java.util.TreeMap<>();
		if (map != null) {
			map.forEach((key, value) -> keyed.put(((Number) key).intValue(), value));
		}
		return keyed;
	}

	/**
	 * A {@code Map}'s values as the driver takes them, at the same keys, in the same order; anything else as it is. A
	 * composite, a collection or a temporary LOB the library made goes as the driver's own object, not the boundary's
	 * proxy of it, which the driver takes in an array but not in a {@code Map}, {@code ORA-17059} (#643).
	 */
	private static Object forDriver(Object values) throws SQLException {
		if (!(values instanceof java.util.Map<?, ?> map)) {
			return values;
		}
		Object[] converted = ScalarCodec.forComposite(map.values().toArray());
		java.util.Map<Object, Object> keyed = new java.util.LinkedHashMap<>(map.size() * 2);
		int i = 0;
		for (Object key : map.keySet()) {
			Object value = converted[i++];
			keyed.put(key, DriverBoundary.real(value));
		}
		return keyed;
	}

	/**
	 * The elements, to be turned into {@code javaElement}. {@code getArray()} returns a {@code
	 * TIMESTAMP WITH TIME ZONE} without the region name, and a {@code DATE} or {@code TIMESTAMP} as a
	 * {@code Timestamp}, through the JVM's time zone; only the driver's own types still carry the region
	 * and the exact local time. {@code getResultSet()} also returns them, but yields nulls for an
	 * {@code INDEX BY}.
	 */
	public static Object[] elements(Array array, Class<?> javaElement) throws SQLException {
		// the driver's own class, behind the boundary's proxy (#147)
		if (!(DriverBoundary.real(array) instanceof ARRAY oracle)) {
			return (Object[]) array.getArray();
		}
		if (javaElement == ZonedDateTime.class || ScalarCodec.isLocalTemporal(javaElement)) {
			return oracleArray(oracle);
		}
		if (javaElement == String.class || javaElement == java.sql.Date.class) {
			// a date written into a String (#199), or read into a java.sql.Date (#204), is read from the driver's own
			// type, as a LocalDateTime is; any other element as before
			// a copy: getArray() gives a typed array, as a Timestamp[], which holds no driver type
			Object[] typed = (Object[]) array.getArray();
			Object[] elements = java.util.Arrays.copyOf(typed, typed.length, Object[].class);
			Object[] own = oracleArray(oracle);
			for (int i = 0; i < elements.length; i++) {
				if (own[i] instanceof oracle.sql.DATE || own[i] instanceof oracle.sql.TIMESTAMP
						|| own[i] instanceof oracle.sql.TIMESTAMPTZ || own[i] instanceof oracle.sql.TIMESTAMPLTZ) {
					elements[i] = own[i];
				}
			}
			return elements;
		}
		return (Object[]) array.getArray();
	}

	/** A call on the driver's own class, which the boundary's proxy cannot stand for: guarded as at the boundary. */
	private static Object[] oracleArray(ARRAY array) throws SQLException {
		return DriverBoundary.guarded("ARRAY.getOracleArray", null, array::getOracleArray);
	}
}
