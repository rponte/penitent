package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.ParameterizedType;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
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
			value = applied == null
					? ScalarCodec.decode(read(statement, position, argument, target.type(), outName), target.type(),
							literalsFor(argument, target.conversion()), connection)
					: applied.fromDatabase(ScalarCodec.decode(read(statement, position, argument,
							applied.databaseType(), outName), applied.databaseType(), target.conversion(), connection));
		}
		received(log, slot, value);
		return value;
	}

	/**
	 * A flag's literals by the parameter's type, where none is declared (#197): {@code 1} and {@code 0} for a number, a
	 * {@code PLS_INTEGER}'s included, which the driver gives as text; {@code Y} and {@code N} for a text.
	 */
	private static ValueConversion literalsFor(Argument argument, ValueConversion conversion) {
		if (argument.isBoolean()) {
			// a BOOLEAN has no literals: one that comes back as 1 or 0, through the block of #138, is read so, whatever
			// @PlsqlBoolean declares; only its nullAs applies
			return ValueConversion.NATIVE_BOOLEAN.withNullAs(conversion.nullAs());
		}
		return argument.isNumeric() ? conversion.forNumber() : conversion;
	}

	/**
	 * A JSON value from its text, as the declared type takes it: see {@link JsonCodec#read}. The driver's
	 * {@code getObject} gives its own type, which needs a connection property.
	 */
	private static Object read(CallableStatement statement, int position, Argument argument, Class<?> declared,
			String outName) throws SQLException {
		if (argument.isJson()) {
			return JsonCodec.read(statement.getString(position), declared);
		}
		Object value = ScalarCodec.read(statement, position, declared);
		if (outName == null || !isFixedLength(argument)) {
			return value;
		}
		// from 32,767 bytes an IN OUT's output is registered as a CLOB (#215), and comes as one
		if (value instanceof java.sql.Clob clob) {
			value = clob.getSubString(1, Math.toIntExact(clob.length()));
		}
		return value instanceof String text ? withoutPadding(text) : value;
	}

	/** A {@code CHAR} or an {@code NCHAR}, which PL/SQL pads with blanks to its length. */
	private static boolean isFixedLength(Argument argument) {
		return "CHAR".equals(argument.dataType()) || "NCHAR".equals(argument.dataType());
	}

	/**
	 * An {@code OUT} or an {@code IN OUT} {@code CHAR} or {@code NCHAR} without the blanks PL/SQL padded it with (#216).
	 * A formal {@code CHAR} parameter has no length of its own: it takes the bind's, 32,767 characters, and PL/SQL pads
	 * the value to it as the routine assigns it, so that {@code 'ab'} and {@code 'ab  '} are the same bytes before they
	 * leave the routine, and no way of calling it tells them apart. The blanks, U+0020, and only they, are taken off: a
	 * tab or a line break is the routine's, and a value is never cut, as a shorter registration would cut it. A return
	 * value, an attribute, a field, an element and a cursor's column have the length Oracle declares, and stay as they
	 * come.
	 */
	static String withoutPadding(String text) {
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == ' ') {
			end--;
		}
		return end == text.length() ? text : text.substring(0, end);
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
			return types.cursor(elementType).readAll(rs, connection, target.conversion(), applied);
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
		return decodeElements(raw, type, javaElement, applied, target.conversion(), connection);
	}

	/**
	 * The elements of one level. An inner collection is a {@code List}, or an array if Java declares
	 * one, decoded with the element type of that level.
	 */
	Object decodeElements(Object[] raw, CollectionType type, java.lang.reflect.Type javaElement,
			AppliedConverter applied, ValueConversion conversion, Connection connection) throws SQLException {
		Class<?> javaClass = classOf(javaElement);
		List<Object> result = new ArrayList<>(raw.length);
		if (type.scalar() != null && type.scalar().isBoolean()) {
			// a BOOLEAN has no literals, whatever @PlsqlBoolean declares: only its nullAs applies, as a scalar's (#556)
			conversion = ValueConversion.NATIVE_BOOLEAN.withNullAs(conversion.nullAs());
		}

		for (Object element : raw) {
			if (applied != null) {
				result.add(applied.fromDatabase(ScalarCodec.decode(element, applied.databaseType(), conversion,
						connection)));
			} else if (element == null) {
				// a scalar's NULL as the conversion reads it: a flag's nullAs (#197); otherwise null
				result.add(type.holdsScalars() ? ScalarCodec.decode(null, javaClass, conversion, connection) : null);
			} else if (type.collectionElement() != null && element instanceof Array inner) {
				java.lang.reflect.Type innerElement = RoutineMetadata.elementTypeOf(javaElement);
				List<?> decoded = (List<?>) decodeElements(OracleArrays.elements(inner, classOf(innerElement)),
						type.collectionElement(), innerElement, null, conversion, connection);
				result.add(javaClass.isArray() ? toJavaArray(decoded, javaClass.getComponentType()) : decoded);
			} else if (element instanceof Struct struct) {
				result.add(types.binding(javaClass, type.compositeElement(), connection).fromStruct(struct, connection));
			} else {
				result.add(ScalarCodec.decode(element, javaClass, conversion, connection));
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
