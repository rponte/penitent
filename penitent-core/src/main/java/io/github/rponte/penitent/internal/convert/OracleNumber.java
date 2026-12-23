package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code NUMBER}, a {@code FLOAT} and the integers, {@code NUMBER(p,0)}, {@code PLS_INTEGER}, {@code INTEGER} and their subtypes, told apart by the description it holds. */
public final class OracleNumber extends Family implements OracleType {

	OracleNumber(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return NUMBER_TAKES;
	}
}
