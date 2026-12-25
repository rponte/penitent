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

	/** Bytes, or a {@code Blob} not the driver's, in a temporary {@code BLOB} (#509). */
	@Override
	Object forStruct(Object held, java.sql.Connection connection) throws java.sql.SQLException {
		return TemporaryLobs.forLob(declared().type(), held, connection);
	}

	/** A parameter's value in a temporary LOB, as an attribute's (#509). */
	@Override
	Object lob(Object encoded, java.sql.Connection connection) throws java.sql.SQLException {
		return TemporaryLobs.forLob(declared().type(), encoded, connection);
	}
}
