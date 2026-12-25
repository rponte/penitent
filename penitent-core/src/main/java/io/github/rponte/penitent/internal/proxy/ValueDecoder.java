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
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.metadata.CollectionType;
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
			Struct struct = (Struct) statement.getObject(position);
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

		requireList(target, routine.qualifiedName(), "a collection");
		java.lang.reflect.Type javaElement = elementGenericOf(target);
		CollectionType type = types.collectionType(argument, routine.schema(), connection);
		AppliedConverter applied = target.converter();
		Class<?> received = applied != null ? applied.databaseType() : classOf(javaElement);

		Array array = (Array) statement.getObject(position);
		if (array == null) {
			// NULL, which Oracle tells from an empty collection, as an attribute, a field and an element are read
			// (#213); Optional<List<T>> is the way without null
			received(log, slot, null);
			return null;
		}
		Object[] raw = OracleArrays.elements(array, received);
		received(log, slot, raw);
		return decodeElements(raw, type, javaElement, applied, target.literals(), connection);
	}

	/**
	 * The elements of one level. An inner collection is a {@code List}, or an array if Java declares
	 * one, decoded with the element type of that level.
	 */
	Object decodeElements(Object[] raw, CollectionType type, java.lang.reflect.Type javaElement,
			AppliedConverter applied, PlsqlBoolean literals, Connection connection) throws SQLException {
		Class<?> javaClass = classOf(javaElement);
		List<Object> result = new ArrayList<>(raw.length);
		// the elements' flag by their type, once for the collection (#457): a BOOLEAN's has no literals, whatever
		// @PlsqlBoolean declares, only its nullAs (#556). A number's literal that is not a number, which validate
		// refuses for a routine (#559), fails as each element is read, as it did
		BooleanStrategy conversion;
		try {
			conversion = type.flagOf(literals);
		} catch (ScalarCodec.ConversionException e) {
			// read as text, whose literals the elements then fail to match, as they are read
			conversion = BooleanStrategy.text(literals);
		}

		// a scalar element received by its type (#596)
		OracleType elementType = type.scalarType();
		for (Object element : raw) {
			if (applied != null) {
				result.add(applied.fromDatabase(elementType == null
						? ScalarCodec.decode(element, applied.databaseType(), conversion, connection)
						: elementType.received(element, applied.databaseType(), conversion, connection)));
			} else if (element == null) {
				// a scalar's NULL as the conversion reads it: a flag's nullAs (#197); otherwise null
				result.add(type.holdsScalars() ? elementType.received(null, javaClass, conversion, connection) : null);
			} else if (type.collectionElement() != null && element instanceof Array inner) {
				java.lang.reflect.Type innerElement = RoutineMetadata.elementTypeOf(javaElement);
				List<?> decoded = (List<?>) decodeElements(OracleArrays.elements(inner, classOf(innerElement)),
						type.collectionElement(), innerElement, null, literals, connection);
				result.add(javaClass.isArray() ? toJavaArray(decoded, javaClass.getComponentType()) : decoded);
			} else if (element instanceof Struct struct) {
				result.add(types.binding(javaClass, type.compositeElement(), connection).fromStruct(struct, connection));
			} else {
				result.add(elementType.received(element, javaClass, conversion, connection));
			}
		}
		return result;
	}

	private static Object toJavaArray(List<?> values, Class<?> component) {
		Object array = java.lang.reflect.Array.newInstance(component, values.size());
		for (int i = 0; i < values.size(); i++) {
			java.lang.reflect.Array.set(array, i, values.get(i));
		}
		return array;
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
