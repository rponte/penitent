package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.binding.JavaProperties;
import io.github.rponte.penitent.internal.binding.TypeBinding;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * The types a block declares, resolved in the session's schema, which {@code ALTER SESSION SET CURRENT_SCHEMA} may
 * change: a block's plan keeps their names, and each call resolves them (#550). The schema is read once per call, and
 * only if the block declares a type; the resolution itself is cached in {@link TypeCache}. One per call, for its
 * checks and its run alike.
 */
final class SessionTypes {

	private final TypeCache types;
	private final Connection connection;
	private String schema;

	SessionTypes(TypeCache types, Connection connection) {
		this.types = types;
		this.connection = connection;
	}

	Connection connection() {
		return connection;
	}

	BlockMetadata.DeclaredType of(String declared) {
		if (schema == null) {
			schema = types.dictionary(connection).currentSchema();
		}
		return types.declaredType(schema, declared, connection);
	}

	/** The binding of {@code declared}, a composite, or of its element, a collection of composites, for {@code java}. */
	List<TypeBinding> bindingsOf(BlockMetadata.DeclaredType declared, java.lang.reflect.Type java) {
		if (declared.isCollection()) {
			java.lang.reflect.Type element = RoutineMetadata.elementTypeOf(java);
			return declared.collection().compositeElement() != null && element instanceof Class<?> elementClass
					? List.of(types.binding(elementClass, declared.collection().compositeElement(), connection))
					: List.of();
		}
		return java instanceof Class<?> javaClass && JavaProperties.isComposite(javaClass)
				? List.of(types.binding(javaClass, declared.composite(), connection))
				: List.of();
	}

	/**
	 * What a block sends of {@code type}, its value's Java type {@code generic}, checked before the call, an
	 * {@code IN}'s as an {@code IN OUT}'s (#562): a collection of {@code BOOLEAN}, which drivers before 23 send wrong
	 * (#224), and, all the way down, the composites it holds, whatever the values.
	 */
	void requireSendable(String name, BlockMetadata.DeclaredType type, java.lang.reflect.Type generic) {
		DriverProfile driver = Session.of(connection).driver();
		if (type.collection() != null && type.collection().holdsBooleans()) {
			driver.requireBooleanElementsSent("parameter " + name, type.collection().innermost().bindName());
		}
		bindingsOf(type, generic).forEach(binding -> binding.requireSendable(driver, connection));
	}

	/** The declared type's name, as the connection names it: see {@code TypeNameIntegration}. */
	static String bindNameOf(BlockMetadata.DeclaredType declared, Connection connection) throws SQLException {
		return declared.isCollection()
				? TypeNameIntegration.collectionNameOf(connection, declared.collection().bindName())
				: TypeNameIntegration.compositeNameOf(connection, declared.composite());
	}

	/**
	 * A {@code PlsqlJson} is Oracle's {@code JSON} type in a block, which has no dictionary to say otherwise (#136): it
	 * crosses from 21c on, with driver 21 or later. Otherwise it is refused before the call, rather than failing in the
	 * driver, {@code Invalid column type}, or in the database, {@code ORA-03115}: the block never runs. Binding it as
	 * text there instead would guess what the block expects, and the library never rewrites a block.
	 */
	static void requireJsonType(Connection connection, String what, String wayOut) {
		DriverProfile profile = Session.of(connection).driver();
		String missing = !profile.dialect().hasJsonType() ? "and Oracle " + profile.database() + " has no such type: "
				: !profile.knowsJson() ? "and driver " + profile.driver() + " does not send it: use driver 21 or later, or "
				: null;
		if (missing != null) {
			throw new PlsqlMappingException(what + " is a PlsqlJson, which in a block is Oracle's JSON type, " + missing
					+ wayOut);
		}
	}
}
