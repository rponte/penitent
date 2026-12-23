package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** PL/SQL's {@code BOOLEAN}, and SQL's from 23ai. */
public final class OracleBoolean extends Family implements OracleType {

	OracleBoolean(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(Boolean.class);
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return CharSequence.class.isAssignableFrom(javaType) ? Texts.textToBoolean(declared()) : null;
	}
}
