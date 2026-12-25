package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** PL/SQL's {@code BOOLEAN}, and SQL's from 23ai. */
public final class OracleBoolean extends Family implements OracleType {

	OracleBoolean(OracleScalar declared) {
		super(declared);
	}

	/** Driver 21 returns {@code false} for a {@code NULL}, and only {@code wasNull()} tells them apart. */
	@Override
	public Object read(java.sql.CallableStatement statement, int position, Class<?> declared, boolean out)
			throws java.sql.SQLException {
		Object value = super.read(statement, position, declared, out);
		return value instanceof Boolean && statement.wasNull() ? null : value;
	}

	@Override
	List<Class<?>> takes() {
		return List.of(Boolean.class);
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return CharSequence.class.isAssignableFrom(javaType) ? Texts.textToBoolean(declared()) : null;
	}

	/** A {@code Boolean} with PL/SQL's own {@code BOOLEAN} code, on every driver version: see {@code Jdbc}. */
	@Override
	public void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException {
		if (bindable instanceof Boolean && OracleScalar.isBoolean(declared().type())) {
			statement.setObject(position, bindable, SqlTypes.PLSQL_BOOLEAN);
		} else {
			super.bind(statement, position, bindable, inOut, where, connection);
		}
	}
}
