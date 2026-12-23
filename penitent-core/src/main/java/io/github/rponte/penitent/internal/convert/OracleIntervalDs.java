package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** An {@code INTERVAL DAY TO SECOND}, as a {@code Duration} or its text. */
public final class OracleIntervalDs extends Family implements OracleType {

	OracleIntervalDs(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(java.time.Duration.class, String.class);
	}
}
