package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.binding.TemporaryLobs;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.BinaryFloatingPoint;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.convert.DeclaredLength;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleTimeZoneCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** Java -> JDBC: the value as the driver has to receive it, a {@code Struct}, an {@code Array} or a scalar. */
final class ValueEncoder {

	private final TypeCache types;

	ValueEncoder(TypeCache types) {
		this.types = types;
	}

	/**
	 * As {@link #encode}, without the temporary LOB that a call binds a text or bytes for a {@code CLOB} or a
	 * {@code BLOB} through: for a tool that writes the value elsewhere, and not to the driver, as the mocks of
	 * {@code penitent-test}, which write a stub's answer as PL/SQL. A composite is encoded as a routine's output, which
	 * is what a stub's value is: see {@link io.github.rponte.penitent.internal.binding.TypeBinding#toStruct(Object,
	 * Connection, boolean)}.
	 */
	Object encodeForWriting(Object value, Argument target, PlsqlBoolean literals, String schema, Connection connection)
			throws SQLException {
		if (value == null) {
			requireNullable(target, schema, connection);
			return null;
		}
		if (target.isStruct()) {
			requireFinite(value, target);
			return types.binding(value.getClass(), target.compositeType(schema), connection).toStruct(value, connection,
					true);
		}
		if (target.isCollection()) {
			requireFinite(value, target);
			return encodeCollection(value, types.collectionType(target, schema, connection), literals, connection, true);
		}
		if (value instanceof Boolean flag) {
			return encodeBoolean(flag, target, literals);
		}
		requireFinite(value, target);
		requireWithinNumber(value, target);
		return encodeScalar(value, target);
	}

	/**
	 * Fails if {@code target} is a RECORD with a {@code NOT NULL} field, sent {@code null} (#436): the driver sends it
	 * as a record of {@code NULL} fields, which the routine reads as such, a {@code NOT NULL} one included, as measured
	 * on 26ai.
	 */
	private void requireNullable(Argument target, String schema, Connection connection) {
		if (target.isStruct()) {
			types.requireNullable(target.compositeType(schema),
					target.isReturnValue() ? "the return value" : target.name(), connection);
		}
	}

	Object encode(Object value, Argument target, PlsqlBoolean literals, String schema, Connection connection)
			throws SQLException {
		requireFinite(value, target);

		if (value == null) {
			requireNullable(target, schema, connection);
			return null;
		}
		if (target.isStruct()) {
			return types.binding(value.getClass(), target.compositeType(schema), connection).toStruct(value, connection);
		}
		if (target.isCollection()) {
			return encodeCollection(value, types.collectionType(target, schema, connection), literals, connection);
		}
		if (value instanceof Boolean flag) {
			// a literal for a CLOB or an NCLOB in a temporary LOB, as a text: as a VARCHAR2, an IN OUT, registered as
			// the LOB, failed in the driver, ORA-17012 (#511)
			return TemporaryLobs.forLob(target.dataType(), encodeBoolean(flag, target, literals), connection);
		}
		requireWithinNumber(value, target);
		return TemporaryLobs.forLob(target.dataType(), encodeScalar(value, target), connection);
	}

	/**
	 * A number beyond {@code NUMBER}'s range, for a type that holds no more than a {@code NUMBER}: refused here, where
	 * the parameter is known, rather than as each driver's own error while binding (see {@code OracleNumberLimits}). A
	 * {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} holds it.
	 */
	private static void requireWithinNumber(Object value, Argument target) {
		if (binaryFloatingPoint(target) || target.isStruct() || target.isCollection()) {
			return;
		}
		try {
			OracleNumberLimits.requireWithinIfNumber(value);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException((target.name() == null ? "the value it returns" : target.name()) + " is "
					+ target.dataType() + ": " + e.getMessage(), e);
		}
	}

	/** A scalar, whose refusal, such as a date beyond Oracle's range, names the parameter as {@code requireFinite} does. */
	private static Object encodeScalar(Object value, Argument target) {
		try {
			return ScalarCodec.encode(value, ValueConversion.DEFAULT);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException((target.name() == null ? "the value it returns" : target.name()) + " is "
					+ target.dataType() + ": " + e.getMessage(), e);
		}
	}

	/** {@code BINARY_DOUBLE} or {@code BINARY_FLOAT}: the types that hold {@code NaN} and the infinities. */
	static boolean binaryFloatingPoint(Argument target) {
		return "BINARY_DOUBLE".equals(target.dataType()) || "BINARY_FLOAT".equals(target.dataType());
	}

	/**
	 * {@code NaN} or an infinity, for a type that does not hold it, such as a {@code NUMBER}: refused here, where the
	 * parameter is known, rather than as the driver's {@code IllegalArgumentException} or {@code NumberFormatException}.
	 */
	private static void requireFinite(Object value, Argument target) {
		boolean finite = value instanceof Double doubleValue ? Double.isFinite(doubleValue)
				: !(value instanceof Float floatValue) || Float.isFinite(floatValue);
		if (!finite && !binaryFloatingPoint(target) && !target.isStruct() && !target.isCollection()) {
			throw new PlsqlMappingException((target.name() == null ? "the value it returns" : target.name()) + " is "
					+ target.dataType() + ", which holds no NaN nor infinity, and the value is " + value
					+ ": declare the parameter BINARY_DOUBLE or BINARY_FLOAT, or send a finite value");
		}
	}

	/**
	 * A dictionary BOOLEAN has no literals; next comes whatever was declared, and finally the
	 * type's default. For a NUMBER the literal goes as a number: as text, Oracle could resolve an
	 * overload to the VARCHAR2 version instead of the one chosen here.
	 */
	private static Object encodeBoolean(Boolean flag, Argument target, PlsqlBoolean literals) {
		if (target.isBoolean()) {
			return flag;
		}
		if (target.isNumeric()) {
			ValueConversion numeric = ValueConversion.from(literals).forNumber();
			String literal = flag ? numeric.trueValue() : numeric.falseValue();
			try {
				return new java.math.BigDecimal(literal);
			} catch (NumberFormatException e) {
				throw new PlsqlMappingException(target.name() + " is " + target.dataType()
						+ ", and the literal '" + literal + "' of @PlsqlBoolean is not a number", e);
			}
		}
		return ScalarCodec.encode(flag, ValueConversion.from(literals));
	}

	/**
	 * The collection's name and the element's are two distinct Oracle identifiers, and both
	 * come from the dictionary. Because it did not derive them, the old code had to declare both
	 * by hand on every call. An element that is itself a collection is encoded the same way, one
	 * level down.
	 */
	Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection)
			throws SQLException {
		return encodeCollection(value, type, literals, connection, false);
	}

	/** As {@link #encodeCollection(Object, CollectionType, PlsqlBoolean, Connection)}, as a routine's output if so. */
	private Object encodeCollection(Object value, CollectionType type, PlsqlBoolean literals, Connection connection,
			boolean asOutput) throws SQLException {

		if (!asOutput && type.scalar() != null && type.scalar().isBoolean()) {
			// sent, which drivers before 23 do wrong (#224); written elsewhere, as a stub's value, it is not sent (#558)
			DriverProfile.requireBooleanElementsSent(connection, type.bindName());
		}
		Object[] elements = toArray(value);
		Object[] encoded = new Object[elements.length];

		for (int i = 0; i < elements.length; i++) {
			Object element = elements[i];
			if (element == null) {
				// a RECORD element goes as one of NULL fields, which is what NULL is for a record in PL/SQL (#368)
				types.requireNullable(type.compositeElement(), "element " + (i + 1) + " of "
						+ type.bindName().replace("\"", ""), connection);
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
				encoded[i] = encodeCollection(element, type.collectionElement(), literals, connection, asOutput);
			} else {
				// a TIMESTAMP WITH LOCAL TIME ZONE element is built by the library: see OracleTimeZoneCodec
				// an element of another kind than the collection's, converted in Java or refused (#199)
				Object sent = TextConversions.toSend(element, type.scalar(),
						"an element of " + type.bindName().replace("\"", ""));
				Object encodedElement = encodeElement(sent, i, type, literals);
				// as the routine counts it, once encoded, as an enum's name() or a flag's literal (#458)
				String position = "element " + (i + 1) + " of " + type.bindName().replace("\"", "");
				DeclaredLength.requireWithin(encodedElement, type.scalar(), position, connection);
				// a character the database's character set has not, which Oracle would replace, silently (#460)
				DatabaseCharset.requireHeld(encodedElement, type.scalar(), position, connection);
				// a CLOB, an NCLOB or a BLOB element in a temporary LOB, as an attribute: as a text or bytes, the
				// driver failed with ORA-17059 (#509)
				encoded[i] = TemporaryLobs.forLob(type.scalarElement(),
						OracleTimeZoneCodec.forComposite(type.scalarElement(), encodedElement, connection), connection);
			}
		}
		return OracleArrays.create(connection, TypeNameIntegration.collectionNameOf(connection, type.bindName()),
				encoded);
	}

	/**
	 * An element, whose refusal names its position, counted from 1: a date beyond Oracle's range, or a number beyond
	 * {@code NUMBER}'s, unless the element is a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}.
	 */
	private static Object encodeElement(Object element, int index, CollectionType type, PlsqlBoolean literals) {
		try {
			Object encoded = element instanceof Boolean flag && type.scalar() != null
					? encodeFlagElement(flag, type, literals)
					: ScalarCodec.encode(element, ValueConversion.from(literals));
			if (!OracleNumberLimits.isBinaryFloatingPoint(type.scalarElement())) {
				OracleNumberLimits.requireWithinIfNumber(encoded);
				return encoded;
			}
			// as the driver takes it, a Double or a Float, a flag's literal included (#508)
			return BinaryFloatingPoint.encoded(encoded, type.scalarElement());
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException("element " + (index + 1) + " of " + type.bindName() + ": " + e.getMessage(),
					e);
		}
	}

	/**
	 * A flag inside a collection, by the element's type (#197): a {@code BOOLEAN} as {@code 1} or {@code 0}, the form
	 * it crosses a collection in; a number as its literal; a text as its literal. Each was sent as the text {@code Y}
	 * or {@code N}, which a {@code BOOLEAN} and a number refused.
	 */
	private static Object encodeFlagElement(Boolean flag, CollectionType type, PlsqlBoolean literals) {
		if (type.scalar().isBoolean()) {
			return flag ? java.math.BigDecimal.ONE : java.math.BigDecimal.ZERO;
		}
		if (type.scalar().isNumber()) {
			ValueConversion numeric = ValueConversion.from(literals).forNumber();
			String literal = flag ? numeric.trueValue() : numeric.falseValue();
			try {
				return new java.math.BigDecimal(literal);
			} catch (NumberFormatException e) {
				throw new ScalarCodec.ConversionException("the element is " + type.scalarElement()
						+ ", and the literal '" + literal + "' of @PlsqlBoolean is not a number", e);
			}
		}
		return ScalarCodec.encode(flag, ValueConversion.from(literals));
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
