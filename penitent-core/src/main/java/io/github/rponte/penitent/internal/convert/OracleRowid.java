package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code ROWID} or a {@code UROWID}, as its text. */
public final class OracleRowid extends Family implements OracleType {

	OracleRowid(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(String.class);
	}
}
