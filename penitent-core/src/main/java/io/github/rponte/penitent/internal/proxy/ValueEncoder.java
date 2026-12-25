package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** Java -> JDBC: the value as the driver has to receive it, a {@code Struct}, an {@code Array} or a scalar. */
final class ValueEncoder {

	private final TypeCache types;

	ValueEncoder(TypeCache types) {
		this.types = types;
	}

	/**
	 * As {@link #encode}, for a tool that writes the value elsewhere, and not to the driver, as the mocks of
	 * {@code penitent-test}, which write a stub's answer as PL/SQL. A scalar is checked by its type, {@code type},
	 * without the temporary LOB a call binds a text or bytes through (see {@link OracleType#writable}, #606). A
	 * composite and a collection are encoded as a routine's output, which is what a stub's value is (see
	 * {@link io.github.rponte.penitent.internal.binding.TypeBinding#toStruct(Object, Connection, boolean)}), with a
	 * temporary LOB for a {@code CLOB} or a {@code BLOB} attribute or element: the driver takes no text nor bytes there,
	 * {@code ORA-17059}, measured with driver 23.
	 */
	Object encodeForWriting(Object value, Argument target, OracleType type, Where where, PlsqlBoolean literals,
			String schema, Connection connection) throws SQLException {
		if (value == null) {
			requireNullable(target, schema, connection);
			return null;
		}
		if (target.isStruct()) {
			return types.binding(value.getClass(), target.compositeType(schema), connection).toStruct(value, connection,
					true);
		}
		if (target.isCollection()) {
			return encodeCollection(value, types.collectionType(target, schema, connection), literals, connection,
					Session.of(connection), true);
		}
		// a stub's value, written as the argument's: its strategy, by its type
		return type.writable(value, CallPlan.flagOf(target, literals), where,
				target.name() == null ? "the value it returns" : target.name());
	}

	/**
	 * Fails if {@code target} is a RECORD with a {@code NOT NULL} field, sent {@code null} (#436): the driver sends it
	 * as a record of {@code NULL} fields, which the routine reads as such, a {@code NOT NULL} one included, as measured
	 * on 26ai.
	 */
	private void requireNullable(Argument target, String schema, Connection connection) {
		if (target.isStruct()) {
			types.requireNullable(target.compositeType(schema),
					new Where.Named(target.isReturnValue() ? "the return value" : target.name()), connection);
		}
	}

	/**
	 * A parameter's {@code NULL}, composite or collection, as a call binds it: a scalar is checked and encoded by its
	 * type, {@link OracleType#bindable} (#592).
	 */
	Object encode(Object value, Argument target, PlsqlBoolean literals, String schema, Connection connection,
			Session session) throws SQLException {
		if (value == null) {
			requireNullable(target, schema, connection);
			return null;
		}
		if (target.isStruct()) {
			return types.binding(value.getClass(), target.compositeType(schema), connection).toStruct(value, connection);
		}
		if (target.isCollection()) {
			return encodeCollection(value, types.collectionType(target, schema, connection), literals, connection,
					session, false);
		}
		throw new IllegalStateException("a scalar is encoded by its type, not here: " + target.name());
	}

	/**
	 * The collection's name and the element's are two distinct Oracle identifiers, and both
	 * come from the dictionary. Because it did not derive them, the old code had to declare both
	 * by hand on every call. An element that is itself a collection is encoded the same way, one
	 * level down.
	 */
	Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection)
			throws SQLException {
		return encodeCollection(value, type, literals, connection, Session.of(connection), false);
	}

	/** As {@link #encodeCollection(Object, CollectionType, PlsqlBoolean, Connection)}, as a routine's output if so. */
	private Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection,
			Session session, boolean asOutput) throws SQLException {

		if (!asOutput && type.scalar() != null && type.scalar().isBoolean()) {
			// sent, which drivers before 23 do wrong (#224); written elsewhere, as a stub's value, it is not sent (#558)
			session.driver().requireBooleanElementsSent(null, type.bindName());
		}
		Object[] elements = toArray(value);
		Object[] encoded = new Object[elements.length];
		// the elements' flag, by their type, once for the collection (#457); a number's literal that is not a number
		// refused as an element that is a flag is encoded, as it was
		BooleanStrategy flag = null;
		RuntimeException flagRefusal = null;
		try {
			flag = type.flagOf(literals);
		} catch (ScalarCodec.ConversionException e) {
			flagRefusal = new ScalarCodec.ConversionException("the element is " + type.scalarElement() + ", and "
					+ e.getMessage(), e);
		}

		Where.Elements where = new Where.Elements(new Where.Named(type.bindName().replace("\"", "")));
		OracleType elementType = type.scalarType();
		java.util.function.UnaryOperator<Object> encoding = elementEncoding(flag, flagRefusal);
		for (int i = 0; i < elements.length; i++) {
			Object element = elements[i];
			if (element == null) {
				// a RECORD element goes as one of NULL fields, which is what NULL is for a record in PL/SQL (#368)
				types.requireNullable(type.compositeElement(), where.at(i), connection);
				encoded[i] = types.emptyRecord(type.compositeElement(), connection);
			} else if (type.compositeElement() != null) {
				encoded[i] = types.binding(element.getClass(), type.compositeElement(), connection).toStruct(element,
						connection, asOutput);
			} else if (type.collectionElement() != null) {
				if (!(element instanceof Collection<?>) && !element.getClass().isArray()) {
					throw new PlsqlMappingException("an element of " + type.bindName() + " is a collection ("
							+ type.collectionElement().bindName() + "), but the Java element is "
							+ element.getClass().getName() + "; send a List or an array");
				}
				encoded[i] = encodeCollection(element, type.collectionElement(), literals, connection, session, asOutput);
			} else {
				// by its type (#608): sent, an element of another kind than the collection's converted in Java or refused
				// (#199); encoded in this path's form of a boolean; checked as the routine counts it, as an enum's name()
				// or a flag's literal (#458); then a CLOB, an NCLOB or a BLOB element in a temporary LOB, as an attribute:
				// as a text or bytes, the driver failed with ORA-17059 (#509); a local time zone's in the library's bytes
				// (#586)
				encoded[i] = encodeElement(element, i, type, elementType, where, session, encoding, connection);
			}
		}
		return OracleArrays.create(connection, TypeNameIntegration.collectionNameOf(connection, type.bindName()),
				encoded);
	}

	/**
	 * An element, encoded and checked against its type: a refusal of the value alone, as a date beyond Oracle's range
	 * or a number beyond {@code NUMBER}'s, names its position, counted from 1; one that names where it is, as the
	 * declared length or the character set, goes as it is.
	 */
	private static Object encodeElement(Object element, int index, CollectionType type, OracleType elementType,
			Where.Elements where, Session session, java.util.function.UnaryOperator<Object> encoding,
			Connection connection) throws SQLException {
		try {
			return elementType.toStructOrArray(element, where, index, encoding, session, connection);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException("element " + (index + 1) + " of " + type.bindName() + ": " + e.getMessage(),
					e);
		}
	}

	/**
	 * This path's form of an element's boolean, as encoded (#608): a native {@code BOOLEAN}'s 1 or 0, as the driver
	 * builds the collection, or {@code flag}'s literal, unless {@code flagRefusal} refuses it, as each element meets
	 * it; anything else as the codec encodes it.
	 */
	private static java.util.function.UnaryOperator<Object> elementEncoding(BooleanStrategy flag,
			RuntimeException flagRefusal) {
		return sent -> {
			if (sent instanceof Boolean value) {
				if (flagRefusal != null) {
					throw flagRefusal;
				}
				// a BOOLEAN element goes as 1 or 0, as the driver builds the collection
				return flag instanceof BooleanStrategy.NativeBoolean ? (value ? java.math.BigDecimal.ONE
						: java.math.BigDecimal.ZERO) : flag.toDatabase(value);
			}
			return ScalarCodec.encode(sent, null);
		};
	}


	static Object[] toArray(Object value) {
		if (value instanceof Object[] array) {
			return array;
		}
		if (value instanceof Collection<?> collection) {
			return collection.toArray();
		}
		if (value.getClass().isArray()) {
			int length = java.lang.reflect.Array.getLength(value);
			Object[] boxed = new Object[length];
			for (int i = 0; i < length; i++) {
				boxed[i] = java.lang.reflect.Array.get(value, i);
			}
			return boxed;
		}
		throw new PlsqlMappingException("expected an array or Collection for a collection parameter, got "
				+ value.getClass().getName());
	}
}
