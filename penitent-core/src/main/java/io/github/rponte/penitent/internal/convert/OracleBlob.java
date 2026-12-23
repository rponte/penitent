package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code BLOB}, as bytes or a {@code java.sql.Blob}. */
public final class OracleBlob extends Family implements OracleType {

	OracleBlob(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(byte[].class, java.sql.Blob.class);
	}
}
