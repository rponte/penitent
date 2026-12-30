package io.github.rponte.penitent.internal.binding;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;

import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.dialect.Session;

/**
 * Where a {@code Struct} of a composite type is made, the one place: by the driver, with {@code createStruct}; or,
 * for a type a package declares where the driver binds none, Oracle 11.2, as a {@link LocalStruct}, which the call's
 * block sends field by field (#452). An OBJECT type is the driver's on every version.
 */
final class Structs {

	private Structs() {
	}

	static Struct create(Connection connection, CompositeType type, Object[] values) throws SQLException {
		if (heldLocally(connection, type)) {
			return new LocalStruct(type.qualifiedBindName(), values);
		}
		return connection.createStruct(TypeNameIntegration.compositeNameOf(connection, type), values);
	}

	/** Whether a value of {@code type} is a {@link LocalStruct} on {@code connection}. */
	static boolean heldLocally(Connection connection, CompositeType type) {
		return type.kind() != CompositeType.Kind.OBJECT && !Session.of(connection).driver().bindsPackageTypes();
	}
}
