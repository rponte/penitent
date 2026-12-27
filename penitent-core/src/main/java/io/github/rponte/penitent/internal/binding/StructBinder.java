package io.github.rponte.penitent.internal.binding;

import java.lang.reflect.Constructor;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.driver.DriverBoundary;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.CompositeType;

/**
 * The walk of a composite's value, an OBJECT's, a RECORD's or a {@code %ROWTYPE}'s, into a {@link Struct} and back
 * (#627): made once with its {@link TypeBinding}, which keeps the rules of the type's shape, and asked by it for each
 * value. Each attribute's value goes to its leaf's type, its nested binder or its collection's {@link ArrayBinder}.
 */
final class StructBinder {

	/** The binding it walks for, whose rules of the shape it asks: what may be written or read, the NOT NULL fields. */
	private final TypeBinding shape;
	private final Class<?> javaType;
	private final CompositeType type;
	private final String oracleTypeName;
	private final List<TypeBinding.Attribute> attributes;
	/** Every attribute of the type, the ones the class ignores included: a Struct's width. */
	private final int width;
	private final Constructor<?> recordConstructor;
	/** The type with every field {@code NULL}, sent where Java has {@code null} for it: none for an OBJECT (#368). */
	private final EmptyRecord empty;
	/** Each attribute's writer, in the order of {@link #attributes}, picked once. */
	private final Writer[] writers;
	/** Each attribute's reader, in the order of {@link #attributes}, picked once. */
	private final Reader[] readers;

	/** How an attribute's value the driver gave, {@code null} included, is read into Java: picked once. */
	@FunctionalInterface
	private interface Reader {
		Object read(Object raw, Connection connection);
	}

	/** How an attribute's value, {@code null} included, is written into the {@code Struct}: picked once. */
	@FunctionalInterface
	private interface Writer {
		Object write(Object raw, Connection connection, Session session, boolean asOutput) throws SQLException;
	}

	StructBinder(TypeBinding shape, Class<?> javaType, CompositeType type, List<TypeBinding.Attribute> attributes,
			int width, Constructor<?> recordConstructor, EmptyRecord empty) {
		this.shape = shape;
		this.javaType = javaType;
		this.type = type;
		this.oracleTypeName = type.qualifiedBindName();
		this.width = width;
		this.recordConstructor = recordConstructor;
		this.empty = empty;
		// a collection's binder, made once with the binding, its composite element's binding in place (#614)
		this.attributes = attributes.stream().map(a -> a.isCollection() ? a.with(arrayOf(a)) : a).toList();
		this.writers = this.attributes.stream().map(this::writerOf).toArray(Writer[]::new);
		this.readers = this.attributes.stream().map(this::readerOfAttribute).toArray(Reader[]::new);
	}

	/**
	 * Java → {@link Struct}, on {@code connection}, with the {@code session} the call already has, handed to each
	 * attribute and each struct it holds (#633); if {@code asOutput}, as a routine's output, the value a stub of
	 * {@code penitent-test} answers with, returned or set in an {@code OUT}: read by whoever called the routine, never
	 * written from, so a class that ignores attributes is not refused, at any depth, and they go {@code NULL} (#178).
	 */
	public Struct toStruct(Object source, Connection connection, Session session, boolean asOutput)
			throws SQLException {
		if (!asOutput) {
			shape.requireWritable();
		}
		// as wide as the type: an attribute the class ignores goes NULL, which writesNull allowed
		Object[] values = new Object[width];
		for (int i = 0; i < writers.length; i++) {
			TypeBinding.Attribute attribute = attributes.get(i);
			values[attribute.attrNo() - 1] = writers[i].write(read(source, attribute), connection, session, asOutput);
		}
		shape.requireNotNullFilled(values, connection);
		try {
			return connection.createStruct(TypeNameIntegration.compositeNameOf(connection, type),
					ScalarCodec.forComposite(values));
		} catch (IllegalArgumentException | ClassCastException | DriverFailure e) {
			// the driver converts the value right here, and does not say which attribute it was; behind the boundary,
			// any runtime exception of the driver comes marked (#147)
			Throwable driver = e instanceof DriverFailure marked ? marked.getCause() : e;
			throw new PlsqlMappingException("a value does not fit in " + oracleTypeName + ": " + driver.getMessage()
					+ ". Attributes: " + describe(values), driver);
		}
	}

	/**
	 * This type with every field {@code NULL}, sent where Java has {@code null} for it as a field or an element, or
	 * {@code null} for an OBJECT, which PL/SQL holds as {@code NULL} itself: see {@link EmptyRecord}.
	 */
	Struct emptyStruct(Connection connection) throws SQLException {
		return empty == null ? null : empty.toStruct(connection);
	}

	private String describe(Object[] values) {
		return attributes.stream()
				.map(attribute -> {
					Object value = values[attribute.attrNo() - 1];
					return attribute.oracleName() + "=" + (value == null ? "null" : value.getClass().getSimpleName());
				})
				.toList().toString();
	}

	/**
	 * The writer of {@code attribute}, picked once (#627): one a converter writes whole, {@code null} included, then by
	 * its type; a composite, {@code null} as one of NULL fields, which is what NULL is for a record in PL/SQL (#368);
	 * a collection by its binder; a scalar by its type. A {@code null} that is neither goes as {@code NULL}.
	 */
	private Writer writerOf(TypeBinding.Attribute attribute) {
		if (attribute.converter() != null && !attribute.converter().elementWise()) {
			return (raw, connection, session, asOutput) -> written(attribute,
					withContext(attribute, () -> attribute.converter().toDatabase(raw)), connection, session);
		}
		if (attribute.isComposite()) {
			return (raw, connection, session, asOutput) -> {
				if (raw == null) {
					attribute.nested().requireNullable(attribute.where(), connection);
					return attribute.nested().emptyStruct(connection);
				}
				return attribute.nested().toStruct(raw, connection, session, asOutput);
			};
		}
		if (attribute.isCollection() && attribute.collection().indexBy() != null) {
			// sent null, the driver gave PL/SQL an INDEX BY it holds uninitialized, ORA-06531 on its COUNT, which
			// PL/SQL itself never makes: an empty one, as a parameter's null is (#227)
			return (raw, connection, session, asOutput) -> encodeCollectionAttribute(attribute,
					raw == null ? java.util.Map.of() : raw, connection, session, asOutput);
		}
		if (attribute.isCollection()) {
			return (raw, connection, session, asOutput) -> raw == null ? null
					: encodeCollectionAttribute(attribute, raw, connection, session, asOutput);
		}
		return (raw, connection, session, asOutput) -> raw == null ? null : written(attribute, raw, connection, session);
	}

	/**
	 * A scalar attribute's value, written by its type (#584): sent, encoded with the attribute's boolean strategy,
	 * checked, then a local time zone's bytes or a temporary LOB, as the type needs. A value of another kind than the
	 * attribute's is converted in Java, or refused, whatever the session (#199); a refusal of the value alone, such as
	 * a date beyond Oracle's range, is framed with the attribute here.
	 */
	private Object written(TypeBinding.Attribute attribute, Object value, Connection connection, Session session)
			throws SQLException {
		try {
			return attribute.type().toStructOrArray(value, attribute.where(), attribute.conversion(), session,
					connection);
		} catch (ScalarCodec.ConversionException e) {
			throw new ScalarCodec.ConversionException("attribute " + attribute.oracleName() + " of " + oracleTypeName
					+ ": " + e.getMessage() + temporaryLobGone(e), e);
		}
	}

	private Object encodeCollectionAttribute(TypeBinding.Attribute attribute, Object raw, Connection connection, Session session,
			boolean asOutput) throws SQLException {

		// an INDEX BY at its keys, a Map's, or a List's from 1, which the driver takes from a Map (#227, #643)
		if (raw instanceof java.util.Map<?, ?> map) {
			requireIntegerKeys(attribute, map);
		}
		// sent, its BOOLEAN elements are checked against the driver, as a parameter's; written as a stub's value, which
		// is not sent, they are not (#615)
		return attribute.array().write(raw, null, session, connection, asOutput);
	}

	/**
	 * The binder of {@code attribute}, a collection (#614), its element's type resolved once with the binding: an
	 * element a converter writes, {@code null} included, then by its type; a RECORD element that is {@code null} as one
	 * of {@code NULL} fields, as a RECORD field is (#368); a composite one by the attribute's binding; any other by its
	 * type, in the attribute's conversion, this path's form of a boolean: that is how a {@code List<Enum>} becomes a
	 * {@code VARCHAR2_LIST}. A LOB element goes in a temporary LOB, as a LOB attribute (#509), by its type (#586, #608);
	 * a refusal of the value alone framed with the attribute. Of a collection of collections (#612), that is the
	 * innermost collection's binder, which each level outward holds, as a parameter's: a {@code List} or an array at
	 * each level, as Java declares it.
	 */
	private ArrayBinder arrayOf(TypeBinding.Attribute attribute) {
		CollectionType collection = attribute.collection().innermost();
		OracleType elementType = attribute.type();
		ArrayBinder.Framing framing = (e, index) -> new ScalarCodec.ConversionException("attribute "
				+ attribute.oracleName() + " of " + oracleTypeName + ": " + e.getMessage() + temporaryLobGone(e), e);
		ArrayBinder.Element element;
		if (attribute.converter() != null) {
			element = (value, index, where, literals, encoding, session, connection, asOutput) -> ArrayBinder.written(
					elementType, withContext(attribute, () -> attribute.converter().toDatabase(value)), index, where,
					encoding, session, connection, framing);
		} else if (collection.compositeElement() != null) {
			element = (value, index, where, literals, encoding, session, connection, asOutput) -> {
				if (value == null) {
					attribute.nested().requireNullable(where.at(index), connection);
					return attribute.nested().emptyStruct(connection);
				}
				return attribute.nested().toStruct(value, connection, session, asOutput);
			};
		} else {
			element = ArrayBinder.scalar(elementType, framing);
		}
		java.util.function.UnaryOperator<Object> encoding = sent -> ScalarCodec.encode(sent, attribute.conversion());
		// the collection's levels, outermost first, and what Java declares at each, a List or an array, with the
		// innermost elements' after them: one more
		List<CollectionType> collections = new ArrayList<>();
		for (CollectionType level = attribute.collection(); level != null; level = level.collectionElement()) {
			collections.add(level);
		}
		List<java.lang.reflect.Type> declared = new ArrayList<>();
		for (java.lang.reflect.Type level = attribute.genericType(); level != null;
				level = RoutineMetadata.elementTypeOf(level)) {
			declared.add(level);
		}
		int innermost = collections.size() - 1;
		// an inner element by its own collection, as a parameter's (#612), and the attribute it is in
		Where.Elements where = new Where.Elements(innermost == 0 ? attribute.where()
				: new Where.Named(collection.bindName().replace("\"", "") + " in " + attribute.where().shown()));
		ArrayBinder binder = new ArrayBinder(collection, where, element, elementType.declared().isBoolean(),
				literals -> encoding, raw -> notACollection(attribute, raw))
				.reading(readerOf(attribute), componentOf(declared.get(innermost)));
		// a collection of collections, as a parameter's (#612): each level outward writes and reads the one inside
		for (int i = innermost - 1; i >= 0; i--) {
			CollectionType level = collections.get(i);
			ArrayBinder inner = binder;
			Class<?> innerElements = classOf(declared.get(i + 2));
			binder = new ArrayBinder(level, new Where.Elements(attribute.where()),
					ArrayBinder.collection(inner, level.bindName()), false, literals -> encoding,
					raw -> notACollection(attribute, raw))
					.reading((value, connection) -> value == null ? null
							: inner.read(OracleArrays.elements((java.sql.Array) value, innerElements), connection),
							componentOf(declared.get(i)));
		}
		return binder;
	}

	/** The component of {@code declared}, an array, or {@code null} for a {@code List}. */
	private static Class<?> componentOf(java.lang.reflect.Type declared) {
		return declared instanceof Class<?> c && c.isArray() ? c.getComponentType() : null;
	}

	private static Class<?> classOf(java.lang.reflect.Type type) {
		if (type instanceof java.lang.reflect.ParameterizedType parameterized) {
			return (Class<?>) parameterized.getRawType();
		}
		return type instanceof Class<?> c ? c : Object.class;
	}

	/**
	 * How an element of {@code attribute}, a collection, is read (#624), into what Java declares, {@code List<T>} or
	 * {@code T[]}: through its converter, {@code null} included; a composite one by the attribute's binding, {@code null}
	 * as it is; any other received by its type (#596), {@code null} included, through the flag's nullAs (#623), named by
	 * its attribute, as a scalar attribute is: a LOB gone, of a RECORD's collection, says why (#529).
	 */
	private ArrayBinder.ElementReader readerOf(TypeBinding.Attribute attribute) {
		OracleType elementType = attribute.type();
		AppliedConverter applied = attribute.converter();
		if (applied != null) {
			Class<?> received = applied.databaseType();
			return (element, connection) -> withContext(attribute, () -> applied.fromDatabase(elementType == null
					? ScalarCodec.decode(element, received, attribute.conversion(), connection)
					: elementType.received(element, received, attribute.conversion(), connection)));
		}
		if (attribute.collection().innermost().compositeElement() != null) {
			return (element, connection) -> element == null ? null
					: attribute.nested().fromStruct((Struct) element, connection);
		}
		// a NULL element too, as the conversion reads it: a flag's nullAs, as a parameter's element (#623)
		return (element, connection) -> withContext(attribute, () -> elementType.received(element,
				attribute.javaElementType(), attribute.conversion(), connection));
	}

	private Object[] toArray(TypeBinding.Attribute attribute, Object raw) {
		Object[] elements = ArrayBinder.elementsOf(raw);
		if (elements == null) {
			throw notACollection(attribute, raw);
		}
		return elements;
	}

	private PlsqlMappingException notACollection(TypeBinding.Attribute attribute, Object raw) {
		return new PlsqlMappingException(attribute.oracleName() + " of " + oracleTypeName
				+ " is a collection in Oracle; declare List<T> or T[] in Java, not " + raw.getClass().getSimpleName());
	}

	/** {@link Struct} → Java. */
	public Object fromStruct(Struct struct, Connection connection) throws SQLException {
		// wherever the value comes from, a cursor's column and a block's included, before the driver's ORA-17001
		shape.requireReadable();
		Object[] values = attributesOf(struct, connection);
		// read by the binding's positions, a value of another shape would run past its end, or fill the wrong properties;
		// a subtype, as a CHILD_T returned as its BASE_T, has more, after its supertype's, which are the ones read
		if (values.length < width || values.length > width && isOfThisType(struct)) {
			throw new StructShapeMismatch(oracleTypeName, values.length, shape.attributeNames());
		}
		return instantiate(values, connection);
	}

	/**
	 * Whether {@code struct} is of this binding's type itself, not of a subtype: by its name, without quotes. A name the
	 * driver spells otherwise, as a {@code %ROWTYPE}'s may be, reads as a subtype, whose attributes beyond this type's
	 * are left: the check stays on the side of reading, never of refusing a value it cannot tell.
	 */
	private boolean isOfThisType(Struct struct) throws SQLException {
		String name = struct.getSQLTypeName();
		return name != null && name.replace("\"", "").equals(oracleTypeName.replace("\"", ""));
	}

	/**
	 * {@code getAttributes()} turns a date into a {@code Timestamp}, through the JVM's time zone, and a
	 * {@code TIMESTAMP WITH TIME ZONE} into an {@code OffsetDateTime}, without the region. The driver's
	 * own types still carry both, so those attributes are taken from them; and a {@code TIMESTAMP WITH LOCAL TIME
	 * ZONE}, whose instant it gives in the JVM's zone.
	 */
	private static Object[] attributesOf(Struct struct, Connection connection) throws SQLException {
		Object[] values = struct.getAttributes();
		// the driver's own class, behind the boundary's proxy, whose call the boundary guards (#147)
		if (DriverBoundary.real(struct) instanceof oracle.sql.STRUCT oracle) {
			oracle.sql.Datum[] datums = DriverBoundary.guarded("STRUCT.getOracleAttributes", connection,
					oracle::getOracleAttributes);
			for (int i = 0; i < values.length; i++) {
				if (datums[i] instanceof oracle.sql.DATE || datums[i] instanceof oracle.sql.TIMESTAMP
						|| datums[i] instanceof oracle.sql.TIMESTAMPTZ || datums[i] instanceof oracle.sql.TIMESTAMPLTZ) {
					values[i] = datums[i];
				}
			}
		}
		return values;
	}

	/** Builds through the record's canonical constructor or the bean's setters. */
	private Object instantiate(Object[] values, Connection connection) {
		List<JavaProperties.Assignment> assignments = new ArrayList<>();
		for (int i = 0; i < readers.length; i++) {
			TypeBinding.Attribute attribute = attributes.get(i);
			assignments.add(new JavaProperties.SimpleAssignment(attribute.javaName(), attribute.writer(),
					readers[i].read(values[attribute.attrNo() - 1], connection)));
		}
		return JavaProperties.instantiate(javaType, recordConstructor, assignments);
	}

	/**
	 * The reader of {@code attribute}, picked once (#627): a composite comes back as a {@link Struct} and a collection
	 * as an {@code Array}, {@code null} as it is; a scalar received by its type, through its converter if it has one.
	 */
	private Reader readerOfAttribute(TypeBinding.Attribute attribute) {
		if (attribute.isComposite()) {
			return (raw, connection) -> {
				if (raw == null) {
					return null;
				}
				try {
					return attribute.nested().fromStruct((Struct) raw, connection);
				} catch (SQLException e) {
					throw failedToRead(attribute, e);
				}
			};
		}
		if (attribute.isCollection()) {
			return (raw, connection) -> {
				if (raw == null) {
					return null;
				}
				try {
					return decodeCollectionAttribute(attribute, raw, connection);
				} catch (SQLException e) {
					throw failedToRead(attribute, e);
				}
			};
		}
		// received by its type (#596)
		AppliedConverter applied = attribute.converter();
		if (applied == null) {
			return (raw, connection) -> withContext(attribute,
					() -> attribute.type().received(raw, attribute.javaType(), attribute.conversion(), connection));
		}
		return (raw, connection) -> withContext(attribute, () -> applied.fromDatabase(
				attribute.type().received(raw, applied.databaseType(), attribute.conversion(), connection)));
	}

	/** Names the attribute, and keeps the driver's exception, its error code and its trace, as the cause (#628). */
	private PlsqlMappingException failedToRead(TypeBinding.Attribute attribute, SQLException e) {
		return new PlsqlMappingException("failed to read attribute " + attribute.oracleName() + " of " + oracleTypeName
				+ ": " + e.getMessage(), e);
	}

	/**
	 * A number beyond {@code NUMBER}'s range, for an attribute or an element whose Oracle type holds no more: refused
	 * here, with the attribute named by {@link #withContext}, rather than as the driver's {@code ORA-17059}. A
	 * {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} holds it (see {@code OracleNumberLimits}), and takes it as its
	 * {@code Double} or {@code Float}.
	 */
	private Object withContext(TypeBinding.Attribute attribute, java.util.function.Supplier<Object> conversion) {
		try {
			return conversion.get();
		} catch (ScalarCodec.ConversionException e) {
			throw new ScalarCodec.ConversionException("attribute " + attribute.oracleName() + " of "
					+ oracleTypeName + ": " + e.getMessage() + temporaryLobGone(e), e);
		}
	}

	/** {@code ORA-22922}, "LOB value does not exist": the LOB was gone when its value was read. */
	private static final int LOB_GONE = 22922;

	/** The explanation, said once however deep the RECORD that held the LOB. */
	private static final String LOB_GONE_WHY = "a temporary LOB that the routine put in a RECORD";

	/**
	 * Why a LOB read from a RECORD or a {@code %ROWTYPE} was gone, or nothing: a temporary LOB that the routine put in
	 * it, which Oracle and the driver free when they convert the RECORD for the driver, before it can be read, whatever
	 * its duration, as plain JDBC shows on every version and driver (#529). A persistent LOB, read from a table, and one
	 * the application sent, are read; an OBJECT's attribute too. Reading it from the RECORD is #532.
	 */
	private String temporaryLobGone(ScalarCodec.ConversionException e) {
		if (type.kind() == CompositeType.Kind.OBJECT || e.getMessage().contains(LOB_GONE_WHY)) {
			return "";
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && sql.getErrorCode() == LOB_GONE) {
				return ". It is " + LOB_GONE_WHY + ", which Oracle frees as it hands the RECORD to the driver, before the"
						+ " LOB can be read, whatever its duration: declare an OBJECT type instead of the RECORD, whose LOBs"
						+ " are read, or hand the LOB back in an OUT of its own";
			}
		}
		return "";
	}

	/** The target is what Java declares: {@code List<T>} or {@code T[]}, read by the attribute's binder (#624). */
	private Object decodeCollectionAttribute(TypeBinding.Attribute attribute, Object raw, Connection connection)
			throws SQLException {
		AppliedConverter applied = attribute.converter();
		// of a collection of collections, its elements are the inner collections, which the binder reads (#612)
		Class<?> received = applied != null ? applied.databaseType()
				: attribute.collection().collectionElement() != null ? java.sql.Array.class
						: attribute.javaElementType();
		if (attribute.collection().indexBy() != null && java.util.Map.class.isAssignableFrom(attribute.javaType())) {
			// with its keys, which the driver gives, its values in their order, read as a List's are (#227, #643)
			java.util.SortedMap<Integer, Object> atKeys = OracleArrays.keyed((java.sql.Array) raw, connection);
			java.util.List<?> values = (java.util.List<?>) attribute.array().read(atKeys.values().toArray(), connection);
			java.util.Map<Integer, Object> map = java.util.SortedMap.class.isAssignableFrom(attribute.javaType())
					? new java.util.TreeMap<>()
					: new java.util.LinkedHashMap<>(values.size() * 2);
			int i = 0;
			for (Integer key : atKeys.keySet()) {
				map.put(key, values.get(i++));
			}
			return map;
		}
		return attribute.array().read(toArray(attribute, OracleArrays.elements((java.sql.Array) raw, received)),
				connection);
	}

	/** Fails unless every key of {@code map}, an {@code INDEX BY PLS_INTEGER} field's, is an {@code Integer}. */
	private void requireIntegerKeys(TypeBinding.Attribute attribute, java.util.Map<?, ?> map) {
		for (Object key : map.keySet()) {
			if (!(key instanceof Integer)) {
				throw new PlsqlMappingException(attribute.oracleName() + " of " + oracleTypeName + " is INDEX BY"
						+ " PLS_INTEGER, and the Map has " + (key == null ? "a null key"
								: "a key of " + key.getClass().getSimpleName())
						+ ", which it cannot hold: give each value an Integer key");
			}
		}
	}

	private Object read(Object source, TypeBinding.Attribute attribute) {
		try {
			attribute.reader().setAccessible(true);
			return attribute.reader().invoke(source);
		} catch (ReflectiveOperationException e) {
			throw new PlsqlMappingException("failed to read " + attribute.javaName()
					+ " of " + javaType.getName() + ": " + e.getMessage());
		}
	}
}
