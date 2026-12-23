package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code BINARY_FLOAT} or a {@code BINARY_DOUBLE}: a number, which holds a {@code NaN} and the infinities. */
public final class OracleBinaryFloat extends Family implements OracleType {

	OracleBinaryFloat(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return NUMBER_TAKES;
	}
}
