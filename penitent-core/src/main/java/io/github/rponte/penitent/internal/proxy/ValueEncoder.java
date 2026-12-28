package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.sql.SQLException;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.binding.ArrayBinder;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** Java -> JDBC: the value as the driver has to receive it, a {@code Struct}, an {@code Array} or a scalar. */
final class ValueEncoder {

	private final TypeCache types;
	/** Each collection's binder, by its name, made once (#614). */
	private final java.util.concurrent.ConcurrentMap<String, ArrayBinder> binders =
			new java.util.concurrent.ConcurrentHashMap<>();

	ValueEncoder(TypeCache types) {
		this.types = types;
	}

	/**
	 * As {@link #encode}, for a tool that writes the value elsewhere, and not to the driver, as the mocks of
	 * {@code penitent-test}, which write a stub's answer as PL/SQL. A scalar is checked by its type, {@code type},
	 * without the temporary LOB a call binds a text or bytes through (see {@link OracleType#writable}, #606). A
	 * composite and a collection are encoded as a routine's output, which is what a stub's value is (see
	 * {@link io.github.rponte.penitent.internal.binding.TypeBinding#toStruct(Object, Connection, Session, boolean)}), with a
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
					Session.of(connection), true);
		}
		if (target.isIndexBy() && value instanceof java.util.Map<?, ?> map) {
			// an INDEX BY with its keys (#227), which the mocks write at them; an INDEX BY VARCHAR2's, Strings, are
			// checked as they are written
			String indexBy = types.collectionType(target, schema, connection).indexBy();
			if (indexBy == null || !indexBy.contains("CHAR")) {
				requireIntegerKeys(map, target.name() == null ? "the value it returns" : target.name());
			}
		}
		if (target.isCollection()) {
			return encodeCollection(value, types.collectionType(target, schema, connection), literals, connection,
					Session.of(connection), true);
		}
		// a stub's value, written as the argument's: its strategy, by its type
		return type.writable(value, CallPlan.flagOf(target, literals), where,
				target.name() == null ? "the value it returns" : target.name(), Session.of(connection), connection);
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
			return types.binding(value.getClass(), target.compositeType(schema), connection).toStruct(value, connection,
					session);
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
	Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection,
			Session session) throws SQLException {
		return encodeCollection(value, type, literals, connection, session, false);
	}

	/** As {@link #encodeCollection(Object, CollectionType, PlsqlBoolean, Connection, Session)}, as a routine's output if so. */
	private Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection,
			Session session, boolean asOutput) throws SQLException {
		return binderOf(type).write(value, literals, session, connection, asOutput);
	}

	/**
	 * The binder of {@code type}, made once and kept (#614); made again if the type was described again, which gives
	 * another description under the same name.
	 */
	private ArrayBinder binderOf(CollectionType type) {
		ArrayBinder binder = binders.get(type.bindName());
		if (binder == null || binder.type() != type) {
			binder = binder(type);
			binders.put(type.bindName(), binder);
		}
		return binder;
	}

	/**
	 * The collection's name and the element's are two distinct Oracle identifiers, and both come from the dictionary.
	 * A RECORD element that is {@code null} goes as one of {@code NULL} fields, which is what {@code NULL} is for a
	 * record in PL/SQL (#368); a composite element by its own class's binding; an element that is itself a collection
	 * the same way, one level down; a scalar one by its type (#608): sent, an element of another kind than the
	 * collection's converted in Java or refused (#199); encoded in this path's form of a boolean; checked as the
	 * routine counts it, as an enum's name() or a flag's literal (#458); then a CLOB, an NCLOB or a BLOB element in a
	 * temporary LOB, as an attribute: as a text or bytes, the driver failed with ORA-17059 (#509); a local time zone's
	 * in the library's bytes (#586). A refusal of a scalar's value alone, as a date beyond Oracle's range or a number
	 * beyond {@code NUMBER}'s, names its position, counted from 1; one that names where it is, as the declared length
	 * or the character set, goes as it is.
	 */
	private ArrayBinder binder(CollectionType type) {
		ArrayBinder.Element element;
		if (type.compositeElement() != null) {
			CompositeType composite = type.compositeElement();
			element = (value, index, where, literals, encoding, session, connection, asOutput) -> {
				if (value == null) {
					types.requireNullable(composite, where.at(index), connection);
					return types.emptyRecord(composite, connection);
				}
				return types.binding(value.getClass(), composite, connection).toStruct(value, connection, session,
						asOutput);
			};
		} else if (type.collectionElement() != null) {
			element = ArrayBinder.collection(binderOf(type.collectionElement()), type.bindName());
		} else {
			element = ArrayBinder.scalar(type.scalarType(), (e, index) -> new PlsqlMappingException("element "
					+ (index + 1) + " of " + type.bindName() + ": " + e.getMessage(), e));
		}
		return new ArrayBinder(type,
				new Where.Elements(new Where.Named(type.bindName().replace("\"", ""))), element,
				type.scalar() != null && type.scalar().isBoolean(), literals -> elementEncoding(type, literals),
				value -> new PlsqlMappingException("expected an array or Collection for a collection parameter, got "
						+ value.getClass().getName()));
	}

	/**
	 * This path's form of an element's boolean, as encoded (#608), by the elements' type, once for the collection
	 * (#457): a native {@code BOOLEAN}'s 1 or 0, as the driver builds the collection, or the flag's literal; a
	 * number's literal that is not a number refused as an element that is a flag is encoded, as it was. Anything else
	 * as the codec encodes it.
	 */
	private static java.util.function.UnaryOperator<Object> elementEncoding(CollectionType type,
			PlsqlBoolean literals) {
		BooleanStrategy flag = null;
		RuntimeException flagRefusal = null;
		try {
			flag = type.flagOf(literals);
		} catch (ScalarCodec.ConversionException e) {
			flagRefusal = new ScalarCodec.ConversionException("the element is " + type.scalarElement() + ", and "
					+ e.getMessage(), e);
		}
		return elementEncoding(flag, flagRefusal);
	}

	/**
	 * As {@link #elementEncoding(CollectionType, PlsqlBoolean)}: {@code flag}'s literal, unless {@code flagRefusal}
	 * refuses it, as each element meets it.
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


	/**
	 * Fails unless every key of {@code map}, an {@code INDEX BY PLS_INTEGER}'s, is an {@code Integer}: a {@code null}
	 * one, which it cannot hold, or one of another type, which the driver refuses, {@code ORA-17068} (#227, #643).
	 */
	static void requireIntegerKeys(java.util.Map<?, ?> map, String what) {
		for (Object key : map.keySet()) {
			if (!(key instanceof Integer)) {
				throw new PlsqlMappingException(what + " is INDEX BY PLS_INTEGER, and the Map has "
						+ (key == null ? "a null key" : "a key of " + key.getClass().getSimpleName())
						+ ", which it cannot hold: give each value an Integer key");
			}
		}
	}

	static Object[] toArray(Object value) {
		Object[] elements = ArrayBinder.elementsOf(value);
		if (elements == null) {
			throw new PlsqlMappingException("expected an array or Collection for a collection parameter, got "
					+ value.getClass().getName());
		}
		return elements;
	}
}
