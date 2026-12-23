package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** An {@code INTERVAL YEAR TO MONTH}, as a {@code Period} or its text. */
public final class OracleIntervalYm extends Family implements OracleType {

	OracleIntervalYm(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(java.time.Period.class, String.class);
	}
}
