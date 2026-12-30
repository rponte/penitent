package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.ParameterizedType;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.binding.ArrayBinder;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** JDBC -> Java: what the database returned, as the {@link JavaTarget} declares it. */
final class ValueDecoder {

	private final TypeCache types;

	ValueDecoder(TypeCache types) {
		this.types = types;
	}

	/**
	 * Composites and collections are logged as they came from the database, which is what a
	 * JavaBean's {@code toString} does not show. Scalars and cursors are logged as Java receives
	 * them: a cursor cannot be read twice.
	 */
	Object decodeValue(CallableStatement statement, int position, Argument argument, JavaTarget target,
			RoutineMetadata routine, Connection connection, CallListener log, CallPlan.Slot slot) throws SQLException {
		// the result has no name: a text it reads is not padded as an OUT's of a fixed length is
		String outName = slot.index() == CallPlan.Slot.RESULT ? null : slot.name();

		if (argument.isStruct()) {
			// field by field where the driver binds no type a package declares (#452)
			// field by field, or through lists holding a collection, where the driver binds no type a package declares
			io.github.rponte.penitent.internal.driver.Carrier carrier = slot instanceof CallPlan.RoutineSlot carried
					? carried.carrier() : null;
			Struct struct = carrier instanceof io.github.rponte.penitent.internal.driver.RecordFields fields
					? fields.read(statement, position)
					: carrier instanceof io.github.rponte.penitent.internal.driver.CollectionLists lists
							? (Struct) lists.read(statement, position)
							: (Struct) statement.getObject(position);
			received(log, slot, struct);
			return struct == null ? null
					: types.binding(target.type(), argument.compositeType(routine.schema()), connection)
							.fromStruct(struct, connection);
		}
		if (argument.isCollection()) {
			return decodeCollection(statement, position, argument, target, routine, connection, log, slot);
		}
		Object value;
		if (argument.isCursor()) {
			value = decodeCursor((java.sql.ResultSet) statement.getObject(position), target, routine.qualifiedName(),
					connection);
		} else {
			AppliedConverter applied = target.converter();
			CallPlan.RoutineSlot routineSlot = (CallPlan.RoutineSlot) slot;
			// read and received by its type (#596): JSON's text, a CHAR's blanks, a BOOLEAN's NULL
			OracleType type = routineSlot.type();
			boolean out = outName != null;
			value = applied == null
					? type.received(type.read(statement, position, target.type(), out), target.type(), routineSlot.flag(),
							connection)
					: applied.fromDatabase(type.received(type.read(statement, position, applied.databaseType(), out),
							applied.databaseType(), routineSlot.flag(), connection));
		}
		received(log, slot, value);
		return value;
	}


	/** The result's slot, of index {@code RESULT}, is the function's return value. */
	private static void received(CallListener log, CallPlan.Slot slot, Object value) {
		if (slot.index() == CallPlan.Slot.RESULT) {
			log.resultRead(value);
		} else {
			log.outRead(slot, value);
		}
	}

	/**
	 * A cursor becomes a {@code List<T>} without {@code @SuppressWarnings}: {@code T} comes from
	 * the declared generic type, not from a cast the compiler cannot check. A per-element converter
	 * makes it a cursor of that scalar.
	 *
	 * @param source what returned the cursor, for the message
	 */
	Object decodeCursor(java.sql.ResultSet cursor, JavaTarget target, String source, Connection connection)
			throws SQLException {

		requireList(target, source, "a cursor");
		Class<?> elementType = elementTypeOf(target);
		AppliedConverter applied = target.converter() != null && target.converter().elementWise()
				? target.converter() : null;

		try (java.sql.ResultSet rs = cursor) {
			if (rs == null) {
				return List.of();
			}
			return types.cursor(elementType).readAll(rs, connection, target.literals(), applied);
		}
	}

	/** The element type comes from the declared {@code List<T>}, not from a cast at the end. */
	private Object decodeCollection(CallableStatement statement, int position, Argument argument,
			JavaTarget target, RoutineMetadata routine, Connection connection, CallListener log, CallPlan.Slot slot)
			throws SQLException {

		if (slot instanceof CallPlan.RoutineSlot carried
				&& carried.carrier() instanceof io.github.rponte.penitent.internal.driver.IndexByText byText) {
			return decodeByText(statement, position, argument, target, routine, connection, log, carried, byText);
		}
		// an INDEX BY read with its keys, a Map, which the driver gives (#227, #643)
		boolean keyed = argument.isIndexBy() && java.util.Map.class.isAssignableFrom(target.type());
		if (!keyed) {
			requireList(target, routine.qualifiedName(), "a collection");
		}
		java.lang.reflect.Type javaElement = keyed ? valueGenericOf(target) : elementGenericOf(target);
		CollectionType type = types.collectionType(argument, routine.schema(), connection);
		AppliedConverter applied = target.converter();
		Class<?> received = applied != null ? applied.databaseType() : classOf(javaElement);

		if (slot instanceof CallPlan.RoutineSlot listed
				&& listed.carrier() instanceof io.github.rponte.penitent.internal.driver.CollectionLists lists) {
			// a collection a package declares on 11.2, read back through lists the driver binds (#452), an INDEX BY's
			// with its keys, in Oracle's order (#679)
			io.github.rponte.penitent.internal.binding.LocalArray taken =
					(io.github.rponte.penitent.internal.binding.LocalArray) lists.taken(statement, position);
			Object[] raw = taken == null ? null : (Object[]) taken.getArray();
			received(log, slot, raw);
			if (raw == null) {
				return null;
			}
			Object read = readerOf(listed.arrays(), type, javaElement, applied, target.literals()).read(raw, connection);
			if (!keyed) {
				return read;
			}
			List<?> values = (List<?>) read;
			java.util.Map<Object, Object> map = java.util.SortedMap.class.isAssignableFrom(target.type())
					? new java.util.TreeMap<>()
					: new java.util.LinkedHashMap<>(raw.length * 2);
			Object[] keys = taken.keys();
			for (int i = 0; i < raw.length; i++) {
				map.put(keys[i], values.get(i));
			}
			return map;
		}
		Array array = (Array) statement.getObject(position);
		if (array == null) {
			// NULL, which Oracle tells from an empty collection, as an attribute, a field and an element are read
			// (#213); Optional<List<T>> is the way without null
			received(log, slot, null);
			return null;
		}
		try {
			if (!keyed) {
				Object[] raw = OracleArrays.elements(array, received);
				received(log, slot, raw);
				return readerOf(((CallPlan.RoutineSlot) slot).arrays(), type, javaElement, applied, target.literals())
						.read(raw, connection);
			}
			// its values in the order of its keys, as getArray() gives them, read as a List's are
			java.util.SortedMap<Integer, Object> atKeys = OracleArrays.keyed(array, connection);
			Object[] raw = atKeys.values().toArray();
			received(log, slot, raw);
			List<?> values = (List<?>) readerOf(((CallPlan.RoutineSlot) slot).arrays(), type, javaElement, applied,
					target.literals()).read(raw, connection);
			java.util.Map<Integer, Object> map = java.util.SortedMap.class.isAssignableFrom(target.type())
					? new java.util.TreeMap<>()
					: new java.util.LinkedHashMap<>(raw.length * 2);
			int i = 0;
			for (Integer key : atKeys.keySet()) {
				map.put(key, values.get(i++));
			}
			return map;
		} catch (SQLException | ScalarCodec.ConversionException e) {
			throw lobOfIndexByGone(e, argument, connection);
		}
	}

	/**
	 * An {@code INDEX BY VARCHAR2} read with its keys (#227, phase 3a): the block hands back its keys, in Oracle's
	 * order, at {@code position}, and its values at the next one, each read as a {@code List}'s element is, into a
	 * {@code LinkedHashMap} in that order, or a {@code TreeMap}.
	 */
	private Object decodeByText(CallableStatement statement, int position, Argument argument, JavaTarget target,
			RoutineMetadata routine, Connection connection, CallListener log, CallPlan.RoutineSlot slot,
			io.github.rponte.penitent.internal.driver.IndexByText byText) throws SQLException {
		java.lang.reflect.Type javaElement = valueGenericOf(target);
		CollectionType type = types.collectionType(argument, routine.schema(), connection);
		AppliedConverter applied = target.converter();
		java.util.SortedMap<Integer, Object> keys = OracleArrays.keyed((Array) statement.getObject(position),
				connection);
		java.util.SortedMap<Integer, Object> held = OracleArrays.keyed((Array) statement.getObject(position + 1),
				connection);
		Object[] raw = new Object[keys.size()];
		int i = 0;
		for (Integer at : keys.keySet()) {
			raw[i++] = byText.values().fromTable(held.get(at));
		}
		received(log, slot, raw);
		try {
			List<?> values = (List<?>) readerOf(slot.arrays(), type, javaElement, applied, target.literals())
					.read(raw, connection);
			java.util.Map<String, Object> map = java.util.SortedMap.class.isAssignableFrom(target.type())
					? new java.util.TreeMap<>()
					: new java.util.LinkedHashMap<>(raw.length * 2);
			i = 0;
			for (Object key : keys.values()) {
				map.put((String) key, values.get(i++));
			}
			return map;
		} catch (SQLException | ScalarCodec.ConversionException e) {
			throw lobOfIndexByGone(e, argument, connection);
		}
	}

	/** {@code ORA-22922}, "LOB value does not exist". */
	private static final int LOB_GONE = 22922;

	/**
	 * {@code e}, a failure reading {@code argument}'s elements, said with why, if it is a LOB that Oracle before 18c
	 * freed as it handed an {@code INDEX BY} back, which no driver reads (#643); as it is otherwise.
	 */
	private static RuntimeException lobOfIndexByGone(Exception e, Argument argument, Connection connection)
			throws SQLException {
		boolean gone = false;
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			gone |= cause instanceof SQLException sql && sql.getErrorCode() == LOB_GONE;
		}
		if (gone && argument.isIndexBy() && !io.github.rponte.penitent.internal.dialect.Session.of(connection).dialect()
				.readsLobsOfIndexBy()) {
			return new ScalarCodec.ConversionException(e.getMessage().strip() + ". Oracle before 18c frees a LOB an"
					+ " INDEX BY holds, a CLOB, an NCLOB, a BLOB or an OBJECT's attribute, as it hands the INDEX BY back,"
					+ " before it can be read: have the routine hand back a TABLE OF, or the LOB in an OUT of its own",
					e);
		}
		if (e instanceof SQLException sql) {
			throw sql;
		}
		return (ScalarCodec.ConversionException) e;
	}

	/** The {@code V} of a {@code Map<Integer, V>}, which may itself be generic. */
	static java.lang.reflect.Type valueGenericOf(JavaTarget target) {
		if (target.generic() instanceof ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 2) {
			return parameterized.getActualTypeArguments()[1];
		}
		throw new PlsqlMappingException(target.description() + " is a Map without its types; declare"
				+ " Map<Integer, SomeType>");
	}

	/**
	 * The binder that reads {@code type} into {@code javaElement}, kept in {@code held}, its slot's (#624): made on the
	 * first read, and again only for another collection.
	 */
	ArrayBinder readerOf(ArrayBinder.Held held, CollectionType type, java.lang.reflect.Type javaElement,
			AppliedConverter applied, PlsqlBoolean literals) {
		ArrayBinder kept = held.of(type);
		return kept != null ? kept : held.keep(reader(type, javaElement, applied, literals, null));
	}

	/**
	 * The elements of one level, read into a {@code List}, or an array of {@code asArrayOf}. An inner collection is a
	 * {@code List}, or an array if Java declares one, read with the element type of that level. The elements' flag by
	 * their type, once for the collection (#457): a BOOLEAN's has no literals, whatever {@code @PlsqlBoolean}
	 * declares, only its nullAs (#556). A number's literal that is not a number, which validate refuses for a routine
	 * (#559), fails as each element is read, as it did: read as text, whose literals the elements then fail to match.
	 * A scalar element is received by its type (#596); a scalar's NULL as the conversion reads it, a flag's nullAs
	 * (#197); a composite one, told by its value, by its class's binding.
	 */
	private ArrayBinder reader(CollectionType type, java.lang.reflect.Type javaElement, AppliedConverter applied,
			PlsqlBoolean literals, Class<?> asArrayOf) {
		Class<?> javaClass = classOf(javaElement);
		BooleanStrategy flag;
		try {
			flag = type.flagOf(literals);
		} catch (ScalarCodec.ConversionException e) {
			flag = BooleanStrategy.text(literals);
		}
		BooleanStrategy conversion = flag;
		OracleType elementType = type.scalarType();
		ArrayBinder.ElementReader read;
		if (applied != null) {
			read = (element, connection) -> applied.fromDatabase(elementType == null
					? ScalarCodec.decode(element, applied.databaseType(), conversion, connection)
					: elementType.received(element, applied.databaseType(), conversion, connection));
		} else {
			java.lang.reflect.Type innerElement = type.collectionElement() == null ? null
					: RoutineMetadata.elementTypeOf(javaElement);
			ArrayBinder inner = type.collectionElement() == null ? null
					: reader(type.collectionElement(), innerElement, null, literals,
							javaClass.isArray() ? javaClass.getComponentType() : null);
			Class<?> innerClass = classOf(innerElement);
			boolean holdsScalars = type.holdsScalars();
			read = (element, connection) -> {
				if (element == null) {
					return holdsScalars ? elementType.received(null, javaClass, conversion, connection) : null;
				}
				if (inner != null && element instanceof Array array) {
					return inner.read(OracleArrays.elements(array, innerClass), connection);
				}
				if (element instanceof Struct struct) {
					return types.binding(javaClass, type.compositeElement(), connection).fromStruct(struct, connection);
				}
				return elementType.received(element, javaClass, conversion, connection);
			};
		}
		return ArrayBinder.forReading(type, read, asArrayOf);
	}

	/** @param source what returns the value: the routine, or the block's {@code :result} */
	static void requireList(JavaTarget target, String source, String what) {
		if (!List.class.isAssignableFrom(target.type())) {
			throw new PlsqlMappingException(target.description() + " of " + source + " is " + what
					+ "; declare List<T>, not " + target.type().getSimpleName());
		}
	}

	private static Class<?> elementTypeOf(JavaTarget target) {
		if (target.generic() instanceof ParameterizedType parameterized
				&& parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
			return element;
		}
		throw new PlsqlMappingException(target.description() + " is a List without an element type; declare"
				+ " List<SomeType>");
	}

	/** Like {@link #elementTypeOf(JavaTarget)}, but the element may itself be generic, as in {@code List<List<String>>}. */
	static java.lang.reflect.Type elementGenericOf(JavaTarget target) {
		if (target.generic() instanceof ParameterizedType parameterized
				&& (parameterized.getActualTypeArguments()[0] instanceof Class<?>
						|| parameterized.getActualTypeArguments()[0] instanceof ParameterizedType)) {
			return parameterized.getActualTypeArguments()[0];
		}
		throw new PlsqlMappingException(target.description() + " is a List without an element type; declare"
				+ " List<SomeType>");
	}

	static Class<?> classOf(java.lang.reflect.Type type) {
		if (type instanceof ParameterizedType parameterized) {
			return (Class<?>) parameterized.getRawType();
		}
		return type instanceof Class<?> c ? c : Object.class;
	}
}
