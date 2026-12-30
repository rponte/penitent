package io.github.rponte.penitent.internal.binding;

import java.sql.ResultSet;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Map;

/**
 * A collection a package declares held in Java, not by the driver: its type's name and its elements, each as its
 * writer gave it, a RECORD's as a {@link LocalStruct}. Where the driver binds no type a package declares, Oracle 11.2
 * (#452), the library builds one in place of {@code createOracleArray}, and the call's block sends it through lists the
 * driver binds ({@code CollectionLists}). An {@code INDEX BY}'s holds its keys too, an {@code Integer} or a
 * {@code String} for each element, in its order (#679).
 */
public final class LocalArray implements java.sql.Array {

	private final String typeName;
	private final Object[] elements;
	private final Object[] keys;

	public LocalArray(String typeName, Object[] elements) {
		this(typeName, elements, null);
	}

	/** An {@code INDEX BY}'s: {@code keys} the element's, one each, or {@code null} for a {@code TABLE OF}'s. */
	public LocalArray(String typeName, Object[] elements, Object[] keys) {
		if (keys != null && keys.length != elements.length) {
			throw new IllegalArgumentException(keys.length + " keys for " + elements.length + " elements");
		}
		this.typeName = typeName;
		this.elements = elements.clone();
		this.keys = keys == null ? null : keys.clone();
	}

	/** An {@code INDEX BY}'s keys, one for each element, in its order; {@code null} for a {@code TABLE OF}'s. */
	public Object[] keys() {
		return keys == null ? null : keys.clone();
	}

	@Override
	public String getBaseTypeName() {
		return typeName;
	}

	@Override
	public int getBaseType() {
		return java.sql.Types.OTHER;
	}

	@Override
	public Object getArray() {
		return elements.clone();
	}

	@Override
	public Object getArray(Map<String, Class<?>> map) {
		return getArray();
	}

	@Override
	public Object getArray(long index, int count) {
		return java.util.Arrays.copyOfRange(elements, (int) index - 1, (int) index - 1 + count);
	}

	@Override
	public Object getArray(long index, int count, Map<String, Class<?>> map) {
		return getArray(index, count);
	}

	@Override
	public ResultSet getResultSet() throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException("a collection held by Penitent has no ResultSet");
	}

	@Override
	public ResultSet getResultSet(Map<String, Class<?>> map) throws SQLFeatureNotSupportedException {
		return getResultSet();
	}

	@Override
	public ResultSet getResultSet(long index, int count) throws SQLFeatureNotSupportedException {
		return getResultSet();
	}

	@Override
	public ResultSet getResultSet(long index, int count, Map<String, Class<?>> map)
			throws SQLFeatureNotSupportedException {
		return getResultSet();
	}

	@Override
	public void free() {
	}

	/** Its elements, as the call log shows a collection. */
	@Override
	public String toString() {
		if (keys == null) {
			return java.util.Arrays.deepToString(elements);
		}
		java.util.StringJoiner shown = new java.util.StringJoiner(", ", "{", "}");
		for (int i = 0; i < keys.length; i++) {
			shown.add(keys[i] + "=" + java.util.Arrays.deepToString(new Object[] { elements[i] })
					.replaceAll("^\\[|\\]$", ""));
		}
		return shown.toString();
	}
}
