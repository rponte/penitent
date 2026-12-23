package io.github.rponte.penitent.internal.binding;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.driver.DriverBoundary;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.binding.JavaProperties.JavaProperty;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.convert.BinaryFloatingPoint;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.DeclaredLength;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleTimeZoneCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.TypeDescription;
import io.github.rponte.penitent.internal.metadata.TypeDescriptions;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineValidation;
import io.github.rponte.penitent.internal.log.CallLog;

/**
 * The binding between a Java type and an Oracle OBJECT, matched by attribute name and checked
 * against {@code ALL_TYPE_ATTRS}.
 *
 * <p>It supports {@code record} and JavaBean. The distinction is not a whim: the entities of this
 * project are mutable beans with builders, and requiring records would couple "use the new API" to
 * "convert everything to records", two refactorings that are better kept apart. A library that only
 * accepted records would also be hostile to adoption, because almost all real code has beans.
 */
public final class TypeBinding {

	/**
	 * The shape of an attribute, which decides how it crosses over: a scalar as is, a composite as a
	 * nested {@link Struct}, or a collection as a {@link java.sql.Array}.
	 *
	 * <p>These are the three the dictionary distinguishes, and the distinction matters: treating a
	 * collection as a composite yields {@code ORA-17060}, and the reverse, a failed cast.
	 */
	private sealed interface Shape {

		record Scalar() implements Shape {
		}

		record Composite(CompositeType type) implements Shape {
		}

		/**
		 * {@code element} is null when the collection holds scalars, and also when it holds collections,
		 * which {@code ofCollections} says.
		 */
		record CollectionOf(String bindName, CompositeType element, String elementTypeName, String indexBy,
				boolean ofCollections, OracleScalar scalar) implements Shape {
		}
	}

	/**
	 * An attribute of the composite type, already resolved to how it is read and written in Java.
	 *
	 * <p>{@code nested} is the binding of a composite attribute, or of a collection attribute's element, built with
	 * this one, all the way down (#178): a class that does not fit a nested type is refused on the method's first
	 * call, whatever the values, as {@code validate} refuses it. The tree is finite: Oracle refuses a type that holds
	 * itself other than through a {@code REF} ({@code PLS-00318}, {@code ORA-04055}), and Penitent does not follow a
	 * {@code REF}.
	 *
	 * <p>{@code javaElementType} only applies to {@link Shape.CollectionOf}: it is the {@code T} of a
	 * {@code List<T>} or {@code T[]} declared in Java, because the dictionary gives the element's
	 * Oracle type but not the Java class it should land in.
	 */
	private record Attribute(int attrNo, String oracleName, String oracleType, String javaName, Class<?> javaType,
			Class<?> javaElementType, Method reader, Method writer, ValueConversion conversion, Shape shape,
			AppliedConverter converter, TypeBinding nested, OracleScalar scalar) {

		/** The same attribute, with the binding of its composite, or of its collection's element. */
		Attribute with(TypeBinding binding) {
			return new Attribute(attrNo, oracleName, oracleType, javaName, javaType, javaElementType, reader, writer,
					conversion, shape, converter, binding, scalar);
		}

		boolean isComposite() {
			return shape instanceof Shape.Composite;
		}

		boolean isCollection() {
			return shape instanceof Shape.CollectionOf;
		}
	}

	private final Class<?> javaType;
	private final CompositeType type;
	private final String oracleTypeName;
	private final List<Attribute> attributes;
	/** Every attribute of the type, in Oracle's order, the ones the class ignores included: a Struct's width. */
	private final List<String> attributeNames;
	/** The attributes the class declares it does not map, with {@link PlsqlIgnoreAttributes} (#178). */
	private final List<String> ignored;
	/** Whether a value may be written all the same, {@code NULL} in {@link #ignored}. */
	private final boolean writesNull;
	/** Those of {@link #ignored} that are an {@code XMLTYPE}, which the driver reads all the same (#386). */
	private final List<String> ignoredXmlTypes;
	private final Constructor<?> recordConstructor;
	/** The type with every field {@code NULL}, sent where Java has {@code null} for it: none for an OBJECT (#368). */
	private final EmptyRecord empty;
	/** The proxy's types, which keep the answer of which fields are {@code NOT NULL} (#436). */
	private final TypeDescriptions types;
	/** The fields that may be {@code NOT NULL}, of a package RECORD, in Oracle's order: see {@link TypeDescriptions}. */
	private final List<String> notNullCandidates;
	/** The fields of {@code PLS_INTEGER}, {@code BINARY_INTEGER} or a subtype of theirs, of a package RECORD (#478). */
	private final List<String> plsqlIntegerFields;
	/** Whether this type, and every one it holds, was found describable: checked once (#478). */
	private volatile boolean described;

	private TypeBinding(Class<?> javaType, CompositeType type, List<Attribute> attributes, List<String> attributeNames,
			List<String> ignored, List<String> ignoredXmlTypes, boolean writesNull, Constructor<?> recordConstructor,
			EmptyRecord empty, TypeDescriptions types, List<String> notNullCandidates, List<String> plsqlIntegerFields) {
		this.types = types;
		this.notNullCandidates = notNullCandidates;
		this.plsqlIntegerFields = plsqlIntegerFields;
		this.attributeNames = attributeNames;
		this.ignored = ignored;
		this.ignoredXmlTypes = ignoredXmlTypes;
		this.writesNull = writesNull;
		this.javaType = javaType;
		this.type = type;
		this.oracleTypeName = type.qualifiedBindName();
		this.attributes = attributes;
		this.recordConstructor = recordConstructor;
		this.empty = empty;
	}

	/**
	 * What a comparison by value of this class leaves out, for a tool that compares values as the database has them,
	 * such as the mocks of {@code penitent-test} (#322): each path, of Oracle attribute names and {@code "*"} for each
	 * element of a collection, from this type down. They are the attributes this class ignores, with
	 * {@link PlsqlIgnoreAttributes}, and those the classes it holds ignore, at any depth, which it says nothing of; and
	 * the attributes {@code fields} map, each a Java field, nested with a dot and through a collection to each of its
	 * elements, as AssertJ's recursive comparison names them.
	 *
	 * @throws IllegalArgumentException for a field this class or the one it holds there does not have, or a path that
	 *         goes on from a field that holds none
	 */
	public List<List<String>> leftOut(List<String> fields) {
		List<List<String>> paths = new ArrayList<>();
		ignoredPaths(List.of(), paths);
		for (String field : fields) {
			paths.add(pathOf(field, field.split("\\.", -1), 0));
		}
		return paths;
	}

	private void ignoredPaths(List<String> prefix, List<List<String>> into) {
		for (String name : ignored) {
			into.add(appended(prefix, name));
		}
		for (Attribute attribute : attributes) {
			if (attribute.nested() != null) {
				List<String> below = appended(prefix, attribute.oracleName());
				attribute.nested().ignoredPaths(attribute.isCollection() ? appended(below, "*") : below, into);
			}
		}
	}

	private List<String> pathOf(String field, String[] names, int from) {
		String name = names[from];
		Attribute attribute = attributes.stream().filter(a -> a.javaName().equals(name)).findFirst().orElse(null);
		if (attribute == null) {
			throw new IllegalArgumentException(javaType.getSimpleName() + " has no field " + name + ": its fields are "
					+ String.join(", ", attributes.stream().map(Attribute::javaName).toList())
					+ (ignored.isEmpty() ? "" : ", and it ignores " + String.join(", ", ignored)
							+ " with @PlsqlIgnoreAttributes, which is never compared"));
		}
		List<String> path = new ArrayList<>(List.of(attribute.oracleName()));
		if (from == names.length - 1) {
			return path;
		}
		if (attribute.nested() == null) {
			throw new IllegalArgumentException(javaType.getSimpleName() + "." + name + " holds no fields, so \"" + field
					+ "\" goes nowhere: it is " + attribute.oracleType());
		}
		if (attribute.isCollection()) {
			path.add("*");
		}
		path.addAll(attribute.nested().pathOf(field, names, from + 1));
		return path;
	}

	private static List<String> appended(List<String> path, String name) {
		List<String> appended = new ArrayList<>(path);
		appended.add(name);
		return List.copyOf(appended);
	}

	/**
	 * Fails if this class, or one it holds at any depth, may not be written: as a value an {@code IN} or an
	 * {@code IN OUT} sends, for {@code validate} and a method's first call, which check it whatever the values.
	 */
	public void requireSendable(DriverProfile driver, Connection connection) {
		requireWritable();
		// which fields are NOT NULL, asked now, for validate and the method's first call, so that a later call only
		// reads the answer, whatever its values (#436): of this type and every one it holds, in one round trip (#479)
		askNotNull(List.of(this), connection);
		requireIgnoredNullable(connection);
		for (Attribute attribute : attributes) {
			if (attribute.shape() instanceof Shape.CollectionOf collection && collection.scalar() != null
					&& collection.scalar().isBoolean()) {
				// a collection of BOOLEAN, which drivers before 23 send wrong (#224)
				String refusal = driver.booleanElementsRefusal(collection.bindName());
				if (refusal != null) {
					throw new PlsqlMappingException(where(attribute) + ": " + refusal);
				}
			}
			if (attribute.nested() != null) {
				attribute.nested().requireSendable(driver, connection);
			} else {
				requireSendableType(attribute);
			}
		}
	}

	/** Fails if a scalar attribute, or a collection's scalar element, has no single conversion to its type (#199). */
	private void requireSendableType(Attribute attribute) {
		boolean whole = attribute.converter() != null && !attribute.converter().elementWise();
		Class<?> sent = whole ? attribute.converter().databaseType() : attribute.javaType();
		OracleScalar target = attribute.scalar();
		if (attribute.shape() instanceof Shape.CollectionOf collection) {
			sent = attribute.converter() != null ? attribute.converter().databaseType() : attribute.javaElementType();
			target = collection.scalar();
		}
		String refusal = TextConversions.sentRefusal(target, sent);
		if (refusal != null) {
			throw new PlsqlMappingException(where(attribute) + " is " + refusal);
		}
	}

	/**
	 * Asks which fields are {@code NOT NULL} of every package RECORD of {@code bindings}, nested ones included, that
	 * was not asked about yet, in one round trip (#479): what a method, or an interface, sends.
	 */
	public static void askNotNull(java.util.Collection<TypeBinding> bindings, Connection connection) {
		Map<CompositeType, List<String>> pending = new java.util.LinkedHashMap<>();
		java.util.Set<TypeBinding> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		TypeDescriptions types = null;
		for (TypeBinding binding : bindings) {
			binding.pending(pending, seen);
			types = binding.types;
		}
		if (types != null) {
			types.askNotNull(pending, connection);
		}
	}

	/** This type's fields to ask about, and those of the types it holds, at any depth, into {@code pending}. */
	private void pending(Map<CompositeType, List<String>> pending, java.util.Set<TypeBinding> seen) {
		if (!seen.add(this)) {
			return;
		}
		if (!notNullCandidates.isEmpty()) {
			pending.putIfAbsent(type, notNullCandidates);
		}
		for (Attribute attribute : attributes) {
			if (attribute.nested() != null) {
				attribute.nested().pending(pending, seen);
			}
		}
	}

	/**
	 * The fields of this type that are {@code NOT NULL} (#436): asked of PL/SQL once for the proxy's types, none of a
	 * type that is not a package RECORD.
	 */
	private Set<String> notNull(Connection connection) {
		return types.notNullFields(type, notNullCandidates, connection);
	}

	/**
	 * Fails if the class ignores a {@code NOT NULL} field with {@code writesNull}, which would send {@code NULL} there
	 * on every call, whatever the values (#436): for {@code validate} and a method's first call, as the other checks
	 * of what a class sends. A mapped field is checked by its value, as it is sent.
	 */
	private void requireIgnoredNullable(Connection connection) {
		if (ignored.isEmpty()) {
			return;
		}
		List<String> refused = ignored.stream().filter(notNull(connection)::contains).toList();
		if (!refused.isEmpty()) {
			throw new PlsqlMappingException(fields(refused) + " of " + oracleTypeName.replace("\"", "") + " "
					+ (refused.size() == 1 ? "is" : "are") + " NOT NULL in PL/SQL, and " + javaType.getSimpleName()
					+ " ignores " + (refused.size() == 1 ? "it" : "them") + " with @PlsqlIgnoreAttributes"
					+ (writesNull ? "(writesNull = true)" : "") + ": Penitent would send NULL there on every call. "
					+ NOT_NULL_FIELD_WHY + " Map " + (refused.size() == 1 ? "the field" : "the fields") + " and give "
					+ (refused.size() == 1 ? "it a value" : "each a value") + ", the initial value the type declares"
					+ " if the routine expects no other; or build the record in a @PlsqlBlock, where it starts at"
					+ " its initial values, and assign only what Java sends; " + NOT_NULL_WAY_OUT);
		}
	}

	/**
	 * Fails if {@code values}, the Struct's, hold {@code NULL} in a {@code NOT NULL} field (#436): a Java {@code null},
	 * or what a converter gave, or an ignored field. Answered from what {@code validate} or the method's first call
	 * asked; asked of PL/SQL here only for a type neither did, as a stub's value.
	 */
	private void requireNotNullFilled(Object[] values, Connection connection) {
		if (notNullCandidates.isEmpty()) {
			return;
		}
		boolean anyNull = false;
		for (Object value : values) {
			anyNull |= value == null;
		}
		if (!anyNull) {
			return;
		}
		Set<String> notNull = notNull(connection);
		List<String> refused = new ArrayList<>();
		for (int i = 0; i < values.length; i++) {
			if (values[i] == null && notNull.contains(attributeNames.get(i))) {
				refused.add(attributeNames.get(i));
			}
		}
		if (refused.isEmpty()) {
			return;
		}
		if (refused.stream().anyMatch(ignored::contains)) {
			requireIgnoredNullable(connection);
		}
		String mapped = refused.stream().map(name -> attributes.stream().filter(a -> a.oracleName().equals(name))
				.findFirst().map(a -> javaType.getSimpleName() + "." + a.javaName()).orElse(name)).toList().toString();
		throw new PlsqlMappingException(fields(refused) + " of " + oracleTypeName.replace("\"", "") + " "
				+ (refused.size() == 1 ? "is" : "are") + " NOT NULL in PL/SQL, and " + mapped.substring(1,
						mapped.length() - 1) + " " + (refused.size() == 1 ? "is" : "are") + " null: Penitent would send"
				+ " NULL there. " + NOT_NULL_FIELD_WHY + " Give " + (refused.size() == 1 ? "it a value" : "each a value")
				+ ", the initial value the type declares if the routine expects no other; " + NOT_NULL_WAY_OUT);
	}

	/**
	 * Fails if this type, sent {@code null} as a field or an element, as a record of {@code NULL} fields (#368), has a
	 * {@code NOT NULL} field (#436). {@code where} names what was {@code null}.
	 */
	void requireNullable(String where, Connection connection) {
		if (notNullCandidates.isEmpty()) {
			return;
		}
		requireRecordNullable(where, type, notNull(connection));
	}

	/**
	 * What a routine may do with a {@code NULL} in a {@code NOT NULL} field, measured on 12.2, 19c, 21c, 23ai and 26ai
	 * with drivers 19, 21 and 23 (#483).
	 */
	private static final String NOT_NULL_RISK = "a routine may read such a field as if it were not NULL, IS NULL giving"
			+ " false and NVL giving NULL: Oracle 12.2 and 19c do so by default, and 21c and later in a routine"
			+ " compiled at PLSQL_OPTIMIZE_LEVEL 1.";

	/** Why a {@code NULL} in a {@code NOT NULL} field alone is refused (#436). */
	public static final String NOT_NULL_FIELD_WHY = "PL/SQL itself refuses a NULL in such a field, at compile time, and "
			+ NOT_NULL_RISK;

	/** Why a {@code null} record, whose {@code NOT NULL} fields would be {@code NULL}, is refused (#436, #483). */
	public static final String NOT_NULL_RECORD_WHY = "PL/SQL accepts NULL for a whole record, as RETURN NULL or a NULL"
			+ " argument, and its fields are then NULL, the NOT NULL ones included; but " + NOT_NULL_RISK;

	/** The way out of every refusal of #436: the feature that sends the {@code NULL} as PL/SQL would (#483). */
	public static final String NOT_NULL_WAY_OUT = "or turn PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off, to send the"
			+ " NULL at that risk";

	/**
	 * Fails if {@code type}, a record sent {@code null}, as one of {@code NULL} fields, has {@code notNull} fields:
	 * {@code where} names what was {@code null}.
	 */
	public static void requireRecordNullable(String where, CompositeType type, Set<String> notNull) {
		if (notNull.isEmpty()) {
			return;
		}
		List<String> fields = List.copyOf(notNull);
		throw new PlsqlMappingException(where + " is null, which Penitent sends as a " + type.qualifiedBindName()
				.replace("\"", "") + " of NULL fields, as PL/SQL holds a NULL record, and " + fields(fields) + " "
				+ (fields.size() == 1 ? "is" : "are") + " NOT NULL in PL/SQL. " + NOT_NULL_RECORD_WHY + " Send a record"
				+ " with a value in " + (fields.size() == 1 ? "that field" : "those fields") + "; " + NOT_NULL_WAY_OUT);
	}

	/**
	 * Fails if the database cannot describe this type, or one it holds at any depth, to the driver (#478): a package
	 * RECORD with a field of an integer subtype of PL/SQL with a {@code RANGE}, such as {@code NATURAL},
	 * {@code POSITIVE} or {@code SIGNTYPE}, or a {@code SUBTYPE ... IS PLS_INTEGER RANGE 1 .. 10}. The driver asks the
	 * database for the type's shape, which it does not give for such a record, so the driver fails with
	 * {@code ORA-17060} whether it sends the record or reads one, measured on 12.2, 23ai and 26ai, with drivers 19 and
	 * 23. A {@code NOT NULL} constraint, {@code SIMPLE_INTEGER} and a subtype without a {@code RANGE} are described.
	 *
	 * <p>The dictionary names every integer subtype alike, so only a type with such a field is asked about, by the
	 * driver itself, once per type while the proxy lives: before any call, so that a routine that returns the record
	 * never runs to have its result refused, and by {@code validate}.
	 */
	public void requireDescribable(Connection connection) {
		if (described) {
			return;
		}
		requireDescribable(connection, java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
		described = true;
	}

	private void requireDescribable(Connection connection, Set<TypeBinding> seen) {
		if (!seen.add(this)) {
			return;
		}
		if (!plsqlIntegerFields.isEmpty() && !types.describable(type, t -> describes(connection))) {
			throw new PlsqlMappingException(undescribableRefusal(type, plsqlIntegerFields));
		}
		for (Attribute attribute : attributes) {
			if (attribute.nested() != null) {
				attribute.nested().requireDescribable(connection, seen);
			}
		}
	}

	/** Whether the driver describes the type: {@code null} if it fails otherwise, which says neither. */
	private Boolean describes(Connection connection) {
		long start = System.nanoTime();
		String name = type.qualifiedBindName().replace("\"", "");
		try {
			connection.createStruct(TypeNameIntegration.compositeNameOf(connection, type),
					new Object[attributeNames.size()]);
			CallLog.driverDescribes(name, "yes", start);
			return true;
		} catch (SQLException e) {
			boolean unresolved = e.getErrorCode() == UNRESOLVED_TYPE;
			CallLog.driverDescribes(name, unresolved ? "no, ORA-17060" : "not known, " + e.getMessage(), start);
			return unresolved ? false : null;
		}
	}

	/** {@code ORA-17060}: the driver could not describe a type. */
	private static final int UNRESOLVED_TYPE = 17060;

	/** Why a RECORD the database cannot describe, with {@code fields} of an integer type of PL/SQL, is refused. */
	static String undescribableRefusal(CompositeType type, List<String> fields) {
		boolean one = fields.size() == 1;
		String which = one ? "its field " + fields.get(0)
				: "one of its fields " + String.join(", ", fields.subList(0, fields.size() - 1)) + " or "
						+ fields.get(fields.size() - 1);
		return type.qualifiedBindName().replace("\"", "") + " cannot be sent nor read (ORA-17060): " + which
				+ " is of an integer subtype with a RANGE, such as NATURAL, POSITIVE or SIGNTYPE, and the database cannot"
				+ " describe such a RECORD to the driver. Declare " + (one ? fields.get(0) : "that field")
				+ " PLS_INTEGER, or build the record in a @PlsqlBlock from scalars, as in declare r "
				+ type.bindName().replace("\"", "") + "; begin r." + fields.get(0) + " := :"
				+ fields.get(0).toLowerCase(java.util.Locale.ROOT) + "; ... end;";
	}

	/** {@code DELAY}, or {@code DELAY and EXPIRATION}, or {@code A, B and C}. */
	private static String fields(List<String> names) {
		return names.size() == 1 ? names.get(0)
				: String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
	}

	/** The attribute, as a message names it: {@code N of SHOP.ORDER_T}. */
	private String where(Attribute attribute) {
		return attribute.oracleName() + " of " + oracleTypeName.replace("\"", "");
	}

	/**
	 * Fails if the class ignores attributes, with {@link PlsqlIgnoreAttributes}, and does not declare
	 * {@code writesNull}: writing it would send {@code NULL} in them, which a routine that writes from the value, as
	 * {@code UPDATE ... SET ROW}, would store, emptying them, without a word (#178).
	 */
	private void requireWritable() {
		if (ignored.isEmpty() || writesNull) {
			return;
		}
		String names = ignored.stream().map(n -> "\"" + n + "\"").collect(java.util.stream.Collectors.joining(", "));
		throw new PlsqlMappingException(javaType.getSimpleName() + " ignores " + String.join(", ", ignored) + " of "
				+ type.bindName() + ", with @PlsqlIgnoreAttributes, so it can be read, but not sent: Penitent would have"
				+ " to send NULL there, and a routine that writes from the value, as UPDATE ... SET ROW, would empty "
				+ (ignored.size() == 1 ? "it" : "them") + ", without a word. If the routines that receive it expect"
				+ " NULL there, declare @PlsqlIgnoreAttributes(value = { " + names + " }, writesNull = true)");
	}

	/** {@code SYS}'s {@code XMLTYPE}, as an ignored attribute of it is named, apart from a type of the schema. */
	private static final String XML_TYPE_NAME = "SYS.XMLTYPE";

	/**
	 * Whether Oracle's XML jars are on the classpath, with {@code oracle.xdb.XMLType}, which the driver needs to read a
	 * composite with an {@code XMLTYPE} attribute, even one the class ignores.
	 */
	private static final boolean XML_JARS = isPresent("oracle.xdb.XMLType");

	private static boolean isPresent(String className) {
		try {
			Class.forName(className, false, TypeBinding.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/**
	 * Fails if the class ignores an {@code XMLTYPE} attribute, with {@link PlsqlIgnoreAttributes}, and Oracle's XML
	 * jars are not on the classpath (#386): the driver reads every attribute of a composite, the ignored ones too, and fails
	 * with {@code ORA-17001} on an {@code XMLTYPE} without them. Sending leaves the attribute {@code NULL}, and works.
	 */
	public void requireReadable() {
		if (ignoredXmlTypes.isEmpty() || XML_JARS) {
			return;
		}
		throw new PlsqlMappingException(javaType.getSimpleName() + " ignores " + String.join(", ", ignoredXmlTypes)
				+ " of " + type.bindName() + ", " + (ignoredXmlTypes.size() == 1 ? "an XMLTYPE" : "XMLTYPEs")
				+ ", with @PlsqlIgnoreAttributes, so it can be sent, but not read: Oracle's driver reads every"
				+ " attribute of the value, the ignored ones too, and cannot read an XMLTYPE without Oracle's XML jars,"
				+ " failing with ORA-17001. Declare the attribute a CLOB or a VARCHAR2 in a type of the application");
	}

	String oracleTypeName() {
		return oracleTypeName;
	}

	/**
	 * Builds the binding, or fails naming exactly what did not match, which is the reason the
	 * validation exists: the alternative is the user getting an {@code ORA-06550} and having to guess.
	 */
	public static TypeBinding of(TypeDescriptions types, Dictionary dictionary, Class<?> javaType, CompositeType type,
			PlsqlConverters converters) {
		return of(types, dictionary, javaType, type, converters, 0);
	}

	/** How deep a type may nest: well beyond any, a bound should the dictionary ever describe a cycle. */
	private static final int MAX_DEPTH = 32;

	private static TypeBinding of(TypeDescriptions types, Dictionary dictionary, Class<?> javaType, CompositeType type,
			PlsqlConverters converters, int depth) {
		if (depth > MAX_DEPTH) {
			throw new PlsqlMappingException(type.bindName() + " nests more than " + MAX_DEPTH
					+ " levels deep, as only a type that holds itself would");
		}

		String oracleType = type.bindName();
		if (javaType == Object.class) {
			// a collection's element declared Object, of a collection of composites (#441)
			throw new PlsqlMappingException(oracleType.replace("\"", "") + " is "
					+ RoutineValidation.COMPOSITE_NOT_OBJECT);
		}
		requireDeclaredTypeToAgree(types, dictionary, javaType, type);
		PlsqlIgnoreAttributes ignoring = javaType.getAnnotation(PlsqlIgnoreAttributes.class);
		java.util.Set<String> toIgnore = new java.util.LinkedHashSet<>();
		if (ignoring != null) {
			for (String name : ignoring.value()) {
				toIgnore.add(JavaProperties.key(name));
			}
		}
		List<OracleAttribute> oracleAttributes = readAttributes(types, dictionary, type, toIgnore);
		requireNoJson(type, oracleAttributes.stream().filter(a -> !toIgnore.contains(JavaProperties.key(a.name())))
				.toList());

		Map<String, JavaProperty> properties = JavaProperties.of(javaType);

		List<Attribute> bound = new ArrayList<>();
		List<String> mismatched = new ArrayList<>();
		List<String> ignored = new ArrayList<>();

		for (OracleAttribute attr : oracleAttributes) {
			JavaProperty property = properties.get(JavaProperties.key(attr.name()));
			if (toIgnore.contains(JavaProperties.key(attr.name()))) {
				if (property != null) {
					throw new PlsqlMappingException(javaType.getSimpleName() + " ignores " + attr.name() + " of "
							+ oracleType + ", with @PlsqlIgnoreAttributes, and maps it too, with "
							+ javaType.getSimpleName() + "." + property.name() + ": one of the two is a mistake. Keep"
							+ " the property to read and write it, or the name in @PlsqlIgnoreAttributes to leave it");
				}
				ignored.add(attr.name());
				continue;
			}
			if (property == null) {
				mismatched.add(attr.name() + " " + attr.typeName());
				continue;
			}
			if (attr.shape() instanceof Shape.CollectionOf collection && collection.ofCollections()
					&& property.elementType() == null) {
				throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is " + collection.bindName()
						+ ", a collection of collections, which is supported as a parameter or return value, not as an"
						+ " attribute");
			}
			if (attr.shape() instanceof Shape.CollectionOf && property.elementType() == null) {
				throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is a collection ("
						+ attr.typeName() + "), but " + javaType.getSimpleName() + "." + property.name()
						+ " is " + property.type().getSimpleName()
						+ "; declare List<T> or T[] to state the element type");
			}
			AppliedConverter applied = ConverterLookup.find(converters, property.annotation(PlsqlConvert.class),
					property.type(), property.elementType(), javaType.getSimpleName() + "." + property.name());
			requireConverterToFit(applied, attr, oracleType, javaType, property);
			Class<?> sent = applied == null ? null : applied.databaseType();
			if (applied == null) {
				requireNotObject(attr, type, javaType, property);
			}
			if (attr.shape() instanceof Shape.CollectionOf collection && collection.indexBy() != null) {
				String indexByRefusal = RoutineValidation.indexByRefusal(sent != null ? sent : property.elementType());
				if (indexByRefusal != null) {
					throw new PlsqlMappingException(attr.name() + " of " + oracleType + ": " + indexByRefusal);
				}
			}
			String refusal = attr.shape() instanceof Shape.CollectionOf collection
					? property.elementType() == null ? null
							: ScalarCodec.temporalRefusal(collection.elementTypeName(),
									sent != null ? sent : property.elementType())
					: ScalarCodec.temporalRefusal(attr.typeName(), sent != null ? sent : property.type());
			if (refusal != null) {
				throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is " + attr.typeName() + ", and "
						+ javaType.getSimpleName() + "." + property.name() + ": " + refusal);
			}
			// a type Penitent does not carry, which was written as its toString() (#206); a date or a time for a
			// text (#199): refused as the binding is made, since it writes and reads the attribute
			boolean ofCollection = attr.shape() instanceof Shape.CollectionOf;
			boolean scalarElements = ofCollection && ((Shape.CollectionOf) attr.shape()).element() == null
					&& !((Shape.CollectionOf) attr.shape()).ofCollections();
			String unknown = attr.shape() instanceof Shape.Scalar
					? TextConversions.unknownRefusal(new OracleScalar(attr.typeName(), null, null, null),
							sent != null ? sent : property.type(), ConverterLookup.javaTypes(converters))
					: scalarElements && property.elementType() != null
							? TextConversions.unknownRefusal(((Shape.CollectionOf) attr.shape()).scalar(),
									sent != null ? sent : property.elementType(), ConverterLookup.javaTypes(converters))
							: null;
			if (unknown != null) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is "
						+ (ofCollection ? "a collection whose element is " : "") + unknown);
			}
			// a LONG RAW field of a RECORD, which no class can map (#124): an OBJECT type cannot have one
			if (attr.shape() instanceof Shape.Scalar && OracleScalar.of(attr.typeName()).isLongRaw()) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is a LONG RAW, which"
						+ " Oracle does not carry in a RECORD: read, it fails with ORA-00600 on the server, and sent,"
						+ " with ORA-17072 in the driver; declare the field a RAW(32767) or a BLOB");
			}
			String textRefusal = ofCollection
					? TextConversions.bothWaysRefusal(((Shape.CollectionOf) attr.shape()).scalar(),
							sent != null ? sent : property.elementType())
					: TextConversions.bothWaysRefusal(new OracleScalar(attr.typeName(), null, null, null),
							sent != null ? sent : property.type());
			if (textRefusal != null) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName()
						+ "." + property.name() + " maps, is " + (ofCollection ? "a collection whose element is " : "")
						+ textRefusal);
			}
			// a LONG field of a RECORD before 18c (#341): Oracle 12.2 carried 100 bytes, and from 255 on, read, failed
			// with ORA-00600 [kopp2pic661] and ORA-07445, which closed the connection, and sent, with ORA-17072
			if (attr.shape() instanceof Shape.Scalar && OracleScalar.of(attr.typeName()).isLong()
					&& dictionary.database() < 18) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is a LONG, which"
						+ " Oracle before 18c does not carry in a RECORD: read, from a few hundred bytes on, it fails"
						+ " with ORA-00600 on the server, which closes the connection, and sent, with ORA-17072 in the"
						+ " driver; declare the field a VARCHAR2(32767) or a CLOB");
			}
			bound.add(new Attribute(attr.attrNo(), attr.name(), attr.typeName(), property.name(), property.type(),
					property.elementType(), property.reader(), property.writer(),
					conversionOf(attr, property.annotation(PlsqlBoolean.class), type.qualifiedBindName().replace("\"", "")),
					attr.shape(), applied, null, attr.scalar()));
		}

		if (!mismatched.isEmpty()) {
			throw new PlsqlMappingException(javaType.getSimpleName() + " does not cover attribute(s) of "
					+ oracleType + ": " + mismatched
					+ ". Available properties: " + properties.keySet()
					+ ". Use @PlsqlAttr to declare the name, or @PlsqlIgnoreAttributes on the class for an attribute it"
					+ " does not map.");
		}
		if (ignoring != null) {
			java.util.Set<String> present = new java.util.HashSet<>();
			oracleAttributes.forEach(a -> present.add(JavaProperties.key(a.name())));
			List<String> absent = java.util.Arrays.stream(ignoring.value())
					.filter(name -> !present.contains(JavaProperties.key(name))).toList();
			if (!absent.isEmpty()) {
				io.github.rponte.penitent.internal.log.CallLog.ignoredAttributesAbsent(javaType, oracleType, absent);
			}
		}

		java.util.Set<String> claimed = new java.util.HashSet<>();
		bound.forEach(attribute -> claimed.add(attribute.javaName()));
		List<String> unclaimed = JavaProperties.unclaimed(properties, claimed);
		if (!unclaimed.isEmpty()) {
			// reading, it would come back null as if the database had sent one; writing, its value would be dropped
			throw new PlsqlMappingException(javaType.getSimpleName() + " has "
					+ (unclaimed.size() == 1 ? "a property" : "properties") + " that no attribute of " + oracleType
					+ " has: " + unclaimed.stream().map(n -> javaType.getSimpleName() + "." + n).toList()
					+ ". Reading, it would come back null, and writing, its value would be dropped, without a word, as"
					+ " after the attribute was dropped or renamed in the database. Map it to an attribute with"
					+ " @PlsqlAttr, or mark it @PlsqlTransient if it is the application's own. Attributes: "
					+ oracleAttributes.stream().map(OracleAttribute::name).toList());
		}

		// once this type is checked, the ones it holds, all the way down: refused now, whatever the values
		List<Attribute> nested = new ArrayList<>(bound.size());
		for (Attribute attribute : bound) {
			nested.add(attribute.with(nestedOf(types, dictionary, attribute, converters, depth)));
		}

		Constructor<?> ctor = javaType.isRecord() ? JavaProperties.canonicalConstructor(javaType) : null;
		return new TypeBinding(javaType, type, List.copyOf(nested),
				oracleAttributes.stream().map(OracleAttribute::name).toList(), List.copyOf(ignored),
				oracleAttributes.stream().filter(a -> ignored.contains(a.name()) && a.isXmlType())
						.map(OracleAttribute::name).toList(),
				ignoring != null && ignoring.writesNull(), ctor, EmptyRecord.of(types, dictionary, type), types,
				types.notNullCandidates(type, dictionary), types.plsqlIntegerFields(type, dictionary));
	}

	/**
	 * The binding of {@code attribute}'s composite, or of its collection's element, if it has one: none for a scalar,
	 * or an attribute a converter writes and reads whole, or element by element.
	 */
	private static TypeBinding nestedOf(TypeDescriptions types, Dictionary dictionary, Attribute attribute,
			PlsqlConverters converters, int depth) {
		if (attribute.converter() != null) {
			return null;
		}
		if (attribute.shape() instanceof Shape.Composite composite) {
			return of(types, dictionary, attribute.javaType(), composite.type(), converters, depth + 1);
		}
		if (attribute.shape() instanceof Shape.CollectionOf collection && collection.element() != null
				&& attribute.javaElementType() != null) {
			return of(types, dictionary, attribute.javaElementType(), collection.element(), converters, depth + 1);
		}
		return null;
	}

	/**
	 * A property declared {@code Object}, refused by the declaration as a parameter is (#441): an attribute that is a
	 * scalar, a composite, or a collection of scalars as {@code List<Object>}. A collection attribute declared
	 * {@code Object} is refused before, saying to declare its element.
	 */
	private static void requireNotObject(OracleAttribute attr, CompositeType type, Class<?> javaType,
			JavaProperty property) {
		String maps = attr.name() + " of " + type.qualifiedBindName().replace("\"", "") + ", which "
				+ javaType.getSimpleName() + "." + property.name() + " maps, is ";
		java.lang.reflect.Type declared = property.genericType();
		boolean object = property.type() == Object.class && RoutineValidation.isObject(declared);
		if (object && attr.shape() instanceof Shape.Composite composite) {
			throw new PlsqlMappingException(maps + composite.type().bindName().replace("\"", "") + ", "
					+ RoutineValidation.compositeNotObject(declared));
		}
		if (object && attr.shape() instanceof Shape.Scalar) {
			OracleScalar scalar = new OracleScalar(attr.typeName(), null, null, null);
			throw new PlsqlMappingException(maps + RoutineValidation.scalarNotObject(scalar.shown(), scalar,
					declared));
		}
		if (RoutineValidation.isObject(RoutineMetadata.elementTypeOf(declared))
				&& attr.shape() instanceof Shape.CollectionOf collection
				&& collection.element() == null && !collection.ofCollections() && collection.scalar() != null) {
			throw new PlsqlMappingException(maps + collection.bindName().replace("\"", "") + ", a collection of "
					+ collection.scalar().shown() + ", " + RoutineValidation.elementNotObject(collection.scalar(),
							RoutineValidation.simpleNameOf(property.genericType())));
		}
	}

	/** A composite attribute has its own attributes, and the converter applies to those. */
	private static void requireConverterToFit(AppliedConverter applied, OracleAttribute attr, String oracleType,
			Class<?> javaType, JavaProperty property) {
		if (applied == null) {
			return;
		}
		boolean fits = attr.shape() instanceof Shape.CollectionOf collection
				? applied.elementWise() && collection.element() == null
				: !(attr.shape() instanceof Shape.Composite) && !applied.elementWise();
		if (!fits) {
			throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is " + attr.typeName() + ", and "
					+ javaType.getSimpleName() + "." + property.name() + " has a converter, which only applies to a"
					+ " scalar value, or to the scalar elements of a collection");
		}
	}

	/**
	 * {@code @PlsqlType} is optional: the dictionary already says which type this argument uses. But
	 * when it is present and disagrees, the class is most likely bound to the wrong type, and saying
	 * so is better than silently matching the attributes of another type.
	 *
	 * <p>The class's name is resolved as a block's {@code @PlsqlType} is, in the session's schema, through a private
	 * or public synonym, or in the schema it names (#313): compared as text, a synonym or a name with its schema
	 * never matched, though it names the very type. The bare name of the type, as before, needs no lookup.
	 */
	private static void requireDeclaredTypeToAgree(TypeDescriptions types, Dictionary dictionary, Class<?> javaType,
			CompositeType type) {
		PlsqlType declared = javaType.getAnnotation(PlsqlType.class);
		if (declared == null) {
			return;
		}
		String declaredName = RoutineMetadata.normalizeTypeName(declared.value());
		if (declaredName.equals(type.simpleName()) || declaredName.equals(type.bindName())) {
			return;
		}
		BlockMetadata.DeclaredType resolved = BlockMetadata.declaredType(types, dictionary,
				dictionary.currentSchema(), declared.value());
		CompositeType named = resolved.composite();
		if (named != null && named.kind() == type.kind() && named.schema().equals(type.schema())
				&& java.util.Objects.equals(named.container(), type.container())
				&& named.simpleName().equals(type.simpleName())) {
			return;
		}
		String which = named == null ? "a collection, " + resolved.collection().bindName()
				: exists(types, dictionary, named) ? named.qualifiedBindName() : "no type that exists";
		throw new PlsqlMappingException(javaType.getSimpleName() + " declares @PlsqlType(\"" + declared.value()
				+ "\"), which names " + which + ", but it is bound here to " + type.qualifiedBindName());
	}

	/** Whether the type a class names exists: a {@code %ROWTYPE}'s table was looked up when it was resolved. */
	private static boolean exists(TypeDescriptions types, Dictionary dictionary, CompositeType named) {
		return named.kind() == CompositeType.Kind.ROWTYPE || types.typecode(
				new TypeDescription.TypeName(named.schema(), named.container(), named.simpleName()), dictionary)
				.isPresent();
	}

	private record OracleAttribute(int attrNo, String name, String typeName, Shape shape, Integer precision,
			Integer scale, Integer length, String charUsed) {

		/** The scalar it is, with its declared length (#431). */
		OracleScalar scalar() {
			return new OracleScalar(typeName, null, precision, scale, length, charUsed);
		}

		boolean isBoolean() {
			return "BOOLEAN".equals(typeName) || "PL/SQL BOOLEAN".equals(typeName);
		}

		/** An ignored {@code XMLTYPE}, the only one there is: any other is refused as the attributes are read. */
		boolean isXmlType() {
			return XML_TYPE_NAME.equals(typeName);
		}

		boolean isNumeric() {
			return typeName != null && (typeName.equals("NUMBER") || typeName.equals("FLOAT")
					|| typeName.contains("BINARY_") || typeName.contains("PLS_INTEGER"));
		}
	}

	/**
	 * The same order as for a parameter: the dictionary BOOLEAN, the annotation, then the dictionary type; for a
	 * collection, its element's type (#197). A type that is neither a number nor a text leaves the literals to the value
	 * read: a number's are {@code 1} and {@code 0}.
	 */
	private static ValueConversion conversionOf(OracleAttribute attribute, PlsqlBoolean annotation, String typeName) {
		boolean ofCollection = attribute.shape() instanceof Shape.CollectionOf;
		OracleScalar scalar = attribute.shape() instanceof Shape.CollectionOf collection ? collection.scalar()
				: attribute.scalar();
		String blanks = ValueConversion.blanksRefusal(annotation);
		if (blanks != null) {
			// on any type (#554)
			throw new PlsqlMappingException(attribute.name() + " of " + typeName + ": " + blanks);
		}
		ValueConversion declared = ValueConversion.from(annotation);
		if (scalar == null) {
			return declared;
		}
		if (scalar.isBoolean()) {
			return ValueConversion.NATIVE_BOOLEAN.withNullAsOf(annotation);
		}
		String refusal = scalar.isNumber() ? ValueConversion.numericLiteralRefusal(annotation) : null;
		if (refusal != null) {
			throw new PlsqlMappingException(attribute.name() + " of " + typeName + " is "
					+ (ofCollection ? "a collection whose element is " : "") + scalar.type() + ", and " + refusal);
		}
		return scalar.isNumber() ? declared.forNumber() : scalar.isText() ? declared.forText() : declared;
	}

	/**
	 * A RECORD with a JSON field, or a {@code %ROWTYPE} of a table with a JSON column, which Oracle allows from 21c on:
	 * the driver cannot describe either, and fails with {@code ORA-17060}. An OBJECT cannot have one, which Oracle
	 * itself refuses.
	 */
	private static void requireNoJson(CompositeType type, List<OracleAttribute> attributes) {
		List<String> json = attributes.stream().filter(a -> "JSON".equals(a.typeName())).map(OracleAttribute::name)
				.toList();
		if (json.isEmpty()) {
			return;
		}
		throw new PlsqlMappingException(
				io.github.rponte.penitent.internal.metadata.RoutineValidation.jsonRefusal(type, json));
	}

	/**
	 * The attributes, read from wherever the dictionary keeps them for each form of composite type.
	 * See {@link CompositeType} for the table of the three.
	 */
	private static List<OracleAttribute> readAttributes(TypeDescriptions types, Dictionary dictionary,
			CompositeType type, java.util.Set<String> toIgnore) {
		// a %ROWTYPE's column of an object type or a collection has its type's owner, and is one in the record too
		List<OracleAttribute> attributes = new java.util.ArrayList<>();
		List<Dictionary.Attribute> described = types.composite(type, dictionary).attributes();
		if (type.isCursorRowtype() && unnamedColumns(described)) {
			throw new PlsqlMappingException(type.bindName() + " is a cursor's %ROWTYPE, whose columns this database's"
					+ " dictionary does not name, as before Oracle 19c, nor does a routine of the package take one of"
					+ " its shape alone: declare a RECORD type in the package's spec, with the cursor's columns as its"
					+ " fields, or use a table's or a view's %ROWTYPE");
		}
		for (Dictionary.Attribute attribute : described) {
			if (toIgnore.contains(JavaProperties.key(attribute.name()))) {
				// ignored: neither read nor written, so its type is neither described nor checked, a REF's included
				attributes.add(new OracleAttribute(attribute.position(), attribute.name(),
						attribute.isXmlType() ? XML_TYPE_NAME : attribute.typeName(), null, attribute.precision(),
						attribute.scale(), attribute.length(), attribute.charUsed()));
				continue;
			}
			if (attribute.isRef()) {
				// not the object it points to, which it was read as before, and a type refers to itself only so
				throw new PlsqlMappingException("attribute " + attribute.name() + " of " + type.simpleName()
						+ " is a REF to " + attribute.typeName() + ", a pointer to a row of an object table, which"
						+ " Penitent does not map: pass the object itself, or follow the REF in PL/SQL");
			}
			if (attribute.isXmlType()) {
				// not a composite of SYS, which it was looked up as before, and refused as one that does not exist
				throw new PlsqlMappingException("attribute " + attribute.name() + " of " + type.simpleName() + " is "
						+ io.github.rponte.penitent.internal.metadata.RoutineValidation.XML_TYPE + ": declare it a CLOB"
						+ " or a VARCHAR2 in a type of the application; or, to send the value without it, leave it out"
						+ " with @PlsqlIgnoreAttributes, which sends it NULL");
			}
			requireNamedCursorColumns(types, dictionary, type, attribute);
			attributes.add(new OracleAttribute(attribute.position(), attribute.name(), attribute.typeName(),
					shapeOf(types, dictionary, type.schema(), attribute.typePackage(), attribute.typeOwner(),
							attribute.typeName()), attribute.precision(), attribute.scale(), attribute.length(),
					attribute.charUsed()));
		}

		if (attributes.isEmpty()) {
			// a synonym of a type, or of a package, of another database, which Oracle did not reach, or of anything
			// not there (#75)
			boolean inPackage = type.container() != null;
			String what = inPackage ? "package " + type.container() : "type " + type.simpleName();
			dictionary.synonymBehind(type.schema(), inPackage ? type.container() : type.simpleName(), true)
					.ifPresent(synonym -> {
						throw new PlsqlMappingException(synonym instanceof Dictionary.Remote remote
								? Dictionary.throughALink(what, remote) + ": declare the type in this database; Oracle"
										+ " does not carry an OBJECT type through a database link either, PLS-00453"
								: Dictionary.broken(what, synonym, inPackage ? "a package" : "a type"));
					});
			throw new PlsqlMappingException("type " + type + " in " + type.schema()
					+ " does not exist, has no attributes, or is not visible to this user"
					+ dictionary.unresolvedHint());
		}
		return attributes;
	}

	/**
	 * The shape of an attribute, decided by the dictionary's {@code typecode}.
	 *
	 * <p>Without an owner, it is a scalar. With an owner, it is a user-defined type, and then only the
	 * {@code typecode} says whether it is an OBJECT/RECORD (becomes a {@code Struct}) or a COLLECTION
	 * (becomes an {@code Array}). The type name alone does not tell: {@code VARCHAR2_LIST} and
	 * {@code PERIOD_T} can both be schema-level types in the same schema, and only one of them is a
	 * collection.
	 */
	private static Shape shapeOf(TypeDescriptions types, Dictionary dictionary, String schema, String container,
			String owner, String typeName) {

		if (owner == null && container == null) {
			return new Shape.Scalar();
		}

		String typeOwner = owner != null ? owner : schema;
		if (typeName != null && typeName.endsWith(ROWTYPE)) {
			// a cursor's %ROWTYPE has its package, a table's has none (#349, #350)
			return container != null ? new Shape.Composite(CompositeType.cursorRowtype(typeOwner, container, typeName))
					: rowtypeShapeOf(typeOwner, typeName);
		}
		String typecode = typecodeOf(types, dictionary, typeOwner, container, typeName);

		if ("COLLECTION".equals(typecode)) {
			String indexBy = RoutineMetadata.indexByOf(types, dictionary, typeOwner, container, typeName);
			RoutineValidation.requireNotIndexedByText(indexBy, container, typeName);
			CollectionType collection = RoutineMetadata.collectionTypeOf(types, dictionary, typeOwner, container,
					typeName);
			return new Shape.CollectionOf(collection.bindName(), collection.compositeElement(),
					RoutineMetadata.elementTypeNameOf(types, dictionary, typeOwner, container, typeName), indexBy,
					collection.collectionElement() != null, collection.scalar() != null ? collection.scalar()
							: OracleScalar.of(RoutineMetadata.elementTypeNameOf(types, dictionary, typeOwner, container,
									typeName)));
		}
		return new Shape.Composite(container != null
				? new CompositeType(CompositeType.Kind.PLSQL_RECORD, typeOwner, container, typeName,
						container + "." + typeName)
				: new CompositeType(CompositeType.Kind.OBJECT, typeOwner, null, typeName, typeName));
	}

	private static final String ROWTYPE = "%ROWTYPE";

	/**
	 * An attribute of a table's or a view's {@code %ROWTYPE}, which the dictionary names {@code TABLE%ROWTYPE} with the
	 * table's owner, as it names a collection's element: read as the table's columns, as the element is (#349).
	 */
	private static Shape rowtypeShapeOf(String owner, String typeName) {
		String table = typeName.substring(0, typeName.length() - ROWTYPE.length());
		return new Shape.Composite(new CompositeType(CompositeType.Kind.ROWTYPE, owner, null, table, typeName));
	}

	/**
	 * A field of a cursor's {@code %ROWTYPE}, which the dictionary names {@code PACKAGE.CURSOR%ROWTYPE} and which the
	 * driver binds by that name, both ways, measured on 12.2, 19c and 26ai with drivers 19, 21 and 23 (#350). Before
	 * 19c, as on Oracle 12.2 and 18c (#347), the dictionary names the cursor's columns {@code ATTR_1},
	 * {@code ATTR_2}..., and their names come from a routine of the package that takes or returns the RECORD, on 12.2;
	 * without one, or on 18c, whose {@code ALL_ARGUMENTS} lists no fields, the field is refused, naming it.
	 */
	private static void requireNamedCursorColumns(TypeDescriptions types, Dictionary dictionary, CompositeType type,
			Dictionary.Attribute attribute) {
		if (attribute.typePackage() == null || attribute.typeName() == null
				|| !attribute.typeName().endsWith(ROWTYPE)) {
			return;
		}
		String owner = attribute.typeOwner() != null ? attribute.typeOwner() : type.schema();
		CompositeType cursor = CompositeType.cursorRowtype(owner, attribute.typePackage(), attribute.typeName());
		if (unnamedColumns(types.composite(cursor, dictionary).attributes())) {
			throw new PlsqlMappingException("field " + attribute.name() + " of " + type.bindName() + " is "
					+ attribute.typePackage() + "." + attribute.typeName() + ", a cursor's %ROWTYPE, whose columns this"
					+ " database's dictionary does not name, as before Oracle 19c, nor a routine of its package that"
					+ " takes or returns it: declare the field as a RECORD of the package, with the cursor's columns as"
					+ " its fields, or as a table's or a view's %ROWTYPE");
		}
	}

	/** Whether a cursor's columns are named as Oracle 12.2's dictionary names them: {@code ATTR_1}, {@code ATTR_2}... */
	private static boolean unnamedColumns(List<Dictionary.Attribute> attributes) {
		return !attributes.isEmpty() && attributes.stream().allMatch(a -> a.name().equals("ATTR_" + a.position()));
	}

	private static String typecodeOf(TypeDescriptions types, Dictionary dictionary, String owner, String container,
			String typeName) {
		return types.typecode(new TypeDescription.TypeName(owner, container, typeName), dictionary)
				.orElseThrow(() -> new PlsqlMappingException(
				"could not find type " + (container != null ? List.of(owner, container, typeName)
						: List.of(owner, typeName)) + " in the dictionary; does it exist and is it visible to this user?"));
	}

	// --- conversion -----------------------------------------------------------------

	/** Java → {@link Struct}, with the attributes in the order Oracle declares them. */
	public Struct toStruct(Object source, Connection connection) throws SQLException {
		return toStruct(source, connection, false);
	}

	/**
	 * As {@link #toStruct(Object, Connection)}; if {@code asOutput}, as a routine's output, the value a stub of
	 * {@code penitent-test} answers with, returned or set in an {@code OUT}: read by whoever called the routine, never
	 * written from, so a class that ignores attributes is not refused, at any depth, and they go {@code NULL} (#178).
	 */
	public Struct toStruct(Object source, Connection connection, boolean asOutput) throws SQLException {
		if (!asOutput) {
			requireWritable();
		}
		// as wide as the type: an attribute the class ignores goes NULL, which writesNull allowed
		Object[] values = new Object[attributeNames.size()];
		for (Attribute attribute : attributes) {
			values[attribute.attrNo() - 1] = encodeAttribute(attribute, read(source, attribute), connection, asOutput);
		}
		requireNotNullFilled(values, connection);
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

	private Object encodeAttribute(Attribute attribute, Object raw, Connection connection, boolean asOutput)
			throws SQLException {
		// a TIMESTAMP WITH LOCAL TIME ZONE attribute is built by the library: see OracleTimeZoneCodec
		if (attribute.converter() != null && !attribute.converter().elementWise()) {
			return TemporaryLobs.forLob(attribute.oracleType(), OracleTimeZoneCodec.forComposite(attribute.oracleType(),
					withContext(attribute, () -> withinLength(withinNumber(attribute.oracleType(), ScalarCodec.encode(
							TextConversions.toSend(attribute.converter().toDatabase(raw), attribute.scalar(),
									where(attribute)), attribute.conversion())), attribute, connection)),
					connection), connection);
		}
		if (raw == null) {
			// a RECORD field goes as one of NULL fields, which is what NULL is for a record in PL/SQL (#368)
			if (attribute.isComposite()) {
				attribute.nested().requireNullable(where(attribute), connection);
				return attribute.nested().emptyStruct(connection);
			}
			return null;
		}
		if (attribute.isComposite()) {
			return attribute.nested().toStruct(raw, connection, asOutput);
		}
		if (attribute.isCollection()) {
			return encodeCollectionAttribute(attribute, raw, connection, asOutput);
		}
		// withContext names the attribute when the value is refused, such as a date beyond Oracle's range; a value of
		// another kind than the attribute's is converted in Java, or refused, whatever the session (#199)
		Object sent = TextConversions.toSend(raw, attribute.scalar(), where(attribute));
		return TemporaryLobs.forLob(attribute.oracleType(), OracleTimeZoneCodec.forComposite(attribute.oracleType(),
				withContext(attribute, () -> withinLength(withinNumber(attribute.oracleType(),
						ScalarCodec.encode(sent, attribute.conversion())), attribute, connection)), connection),
				connection);
	}

	/**
	 * {@code sent}, once it is within the attribute's declared length (#431): the value as encoded, the text an enum,
	 * a {@code UUID} or {@code @PlsqlBoolean}'s literal becomes, which is what the driver writes.
	 */
	private Object withinLength(Object sent, Attribute attribute, Connection connection) {
		DeclaredLength.requireWithin(sent, attribute.scalar(), where(attribute), connection);
		// a character the database's character set has not, which Oracle would replace, silently (#460)
		DatabaseCharset.requireHeld(sent, attribute.scalar(), where(attribute), connection);
		return sent;
	}

	/** {@code sent}, an element of a collection attribute, if within its declared length (#458), named by position. */
	private static Object withinElementLength(Object sent, OracleScalar element, String position,
			Connection connection) {
		DeclaredLength.requireWithin(sent, element, position, connection);
		DatabaseCharset.requireHeld(sent, element, position, connection);
		return sent;
	}

	private Object encodeCollectionAttribute(Attribute attribute, Object raw, Connection connection,
			boolean asOutput) throws SQLException {

		Shape.CollectionOf collection = (Shape.CollectionOf) attribute.shape();
		requireNotOfCollections(attribute, collection);
		if (collection.indexBy() != null) {
			throw new PlsqlMappingException(attribute.oracleName() + " of " + oracleTypeName
					+ " is INDEX BY, and the driver would write it starting at index 0, not 1. Declare the field with"
					+ " a TABLE OF collection");
		}
		if (collection.scalar() != null && collection.scalar().isBoolean()) {
			DriverProfile.requireBooleanElementsSent(connection, collection.bindName());
		}
		Object[] source = toArray(attribute, raw);
		Object[] encoded = new Object[source.length];

		for (int i = 0; i < source.length; i++) {
			Object element = source[i];
			OracleScalar elementType = collection.scalar();
			String where = "an element of " + where(attribute);
			String position = "element " + (i + 1) + " of " + where(attribute);
			if (attribute.converter() != null) {
				// a LOB element in a temporary LOB, as a LOB attribute (#509)
				encoded[i] = TemporaryLobs.forLob(collection.elementTypeName(), OracleTimeZoneCodec.forComposite(
						collection.elementTypeName(), withContext(attribute, () -> withinElementLength(withinNumber(
								collection.elementTypeName(), ScalarCodec.encode(TextConversions.toSend(
										attribute.converter().toDatabase(element), elementType, where),
										attribute.conversion())), elementType, position, connection)), connection),
						connection);
			} else if (source[i] == null) {
				// a RECORD element goes as one of NULL fields, as a RECORD field does (#368)
				if (collection.element() != null) {
					attribute.nested().requireNullable(position, connection);
					encoded[i] = attribute.nested().emptyStruct(connection);
				} else {
					encoded[i] = null;
				}
			} else if (collection.element() != null) {
				encoded[i] = attribute.nested().toStruct(source[i], connection, asOutput);
			} else {
				// the element inherits the attribute's conversion: that is how a List<Enum> becomes a VARCHAR2_LIST
				Object sent = TextConversions.toSend(element, elementType, where);
				// a LOB element in a temporary LOB, as a LOB attribute (#509)
				encoded[i] = TemporaryLobs.forLob(collection.elementTypeName(), OracleTimeZoneCodec.forComposite(
						collection.elementTypeName(), withContext(attribute, () -> withinElementLength(withinNumber(
								collection.elementTypeName(), ScalarCodec.encode(sent, attribute.conversion())),
								elementType, position, connection)), connection), connection);
			}
		}
		return OracleArrays.create(connection, TypeNameIntegration.collectionNameOf(connection, collection.bindName()),
				encoded);
	}

	/**
	 * Only when there is a value: a null attribute crosses without looking inside, as it did before a
	 * collection of collections was recognized.
	 */
	private void requireNotOfCollections(Attribute attribute, Shape.CollectionOf collection) {
		if (collection.ofCollections()) {
			throw new PlsqlMappingException(attribute.oracleName() + " of " + oracleTypeName + " is "
					+ collection.bindName() + ", a collection of collections, which is supported as a parameter or"
					+ " return value, not as an attribute");
		}
	}

	private Object[] toArray(Attribute attribute, Object raw) {
		if (raw instanceof java.util.Collection<?> collection) {
			return collection.toArray();
		}
		if (raw instanceof Object[] array) {
			return array;
		}
		if (raw.getClass().isArray()) {
			int length = java.lang.reflect.Array.getLength(raw);
			Object[] boxed = new Object[length];
			for (int i = 0; i < length; i++) {
				boxed[i] = java.lang.reflect.Array.get(raw, i);
			}
			return boxed;
		}
		throw new PlsqlMappingException(attribute.oracleName() + " of " + oracleTypeName
				+ " is a collection in Oracle; declare List<T> or T[] in Java, not "
				+ raw.getClass().getSimpleName());
	}

	/** {@link Struct} → Java. */
	public Object fromStruct(Struct struct, Connection connection) throws SQLException {
		// wherever the value comes from, a cursor's column and a block's included, before the driver's ORA-17001
		requireReadable();
		Object[] values = attributesOf(struct, connection);
		// read by the binding's positions, a value of another shape would run past its end, or fill the wrong properties;
		// a subtype, as a CHILD_T returned as its BASE_T, has more, after its supertype's, which are the ones read
		if (values.length < attributeNames.size() || values.length > attributeNames.size() && isOfThisType(struct)) {
			throw new StructShapeMismatch(oracleTypeName, values.length, attributeNames);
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
		for (Attribute attribute : attributes) {
			assignments.add(new JavaProperties.SimpleAssignment(attribute.javaName(), attribute.writer(),
					decodeAttribute(attribute, values[attribute.attrNo() - 1], connection)));
		}
		return JavaProperties.instantiate(javaType, recordConstructor, assignments);
	}

	/** A composite attribute comes back as a {@link Struct} and a collection one as an {@code Array}. */
	private Object decodeAttribute(Attribute attribute, Object raw, Connection connection) {
		if (raw == null && (attribute.isComposite() || attribute.isCollection())) {
			return null;
		}
		try {
			if (attribute.isComposite()) {
				return attribute.nested().fromStruct((Struct) raw, connection);
			}
			if (attribute.isCollection()) {
				return decodeCollectionAttribute(attribute, raw, connection);
			}
		} catch (SQLException e) {
			throw new PlsqlMappingException("failed to read attribute "
					+ attribute.oracleName() + " of " + oracleTypeName + ": " + e.getMessage());
		}
		return withContext(attribute, () -> {
			AppliedConverter applied = attribute.converter();
			return applied == null
					? ScalarCodec.decode(raw, attribute.javaType(), attribute.conversion(), connection)
					: applied.fromDatabase(
							ScalarCodec.decode(raw, applied.databaseType(), attribute.conversion(), connection));
		});
	}

	/**
	 * A number beyond {@code NUMBER}'s range, for an attribute or an element whose Oracle type holds no more: refused
	 * here, with the attribute named by {@link #withContext}, rather than as the driver's {@code ORA-17059}. A
	 * {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} holds it (see {@code OracleNumberLimits}), and takes it as its
	 * {@code Double} or {@code Float}.
	 */
	private static Object withinNumber(String oracleType, Object encoded) {
		if (!OracleNumberLimits.isBinaryFloatingPoint(oracleType)) {
			OracleNumberLimits.requireWithinIfNumber(encoded);
			return encoded;
		}
		// as the driver takes it, a Double or a Float, a flag's literal included (#508)
		return BinaryFloatingPoint.encoded(encoded, oracleType);
	}

	private Object withContext(Attribute attribute, java.util.function.Supplier<Object> conversion) {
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

	/** The target is what Java declares: {@code List<T>} or {@code T[]}. */
	private Object decodeCollectionAttribute(Attribute attribute, Object raw, Connection connection)
			throws SQLException {
		Shape.CollectionOf collection = (Shape.CollectionOf) attribute.shape();
		requireNotOfCollections(attribute, collection);
		AppliedConverter applied = attribute.converter();
		Class<?> received = applied != null ? applied.databaseType() : attribute.javaElementType();
		Object[] source = toArray(attribute, OracleArrays.elements((java.sql.Array) raw, received));

		List<Object> decoded = new ArrayList<>(source.length);
		for (Object element : source) {
			if (applied != null) {
				decoded.add(withContext(attribute, () -> applied.fromDatabase(
						ScalarCodec.decode(element, received, attribute.conversion(), connection))));
			} else if (element == null) {
				decoded.add(null);
			} else if (collection.element() != null) {
				decoded.add(attribute.nested().fromStruct((Struct) element, connection));
			} else {
				// named by its attribute, as a scalar attribute is: a LOB gone, of a RECORD's collection, says why (#529)
				decoded.add(withContext(attribute, () -> ScalarCodec.decode(element, attribute.javaElementType(),
						attribute.conversion(), connection)));
			}
		}

		if (attribute.javaType().isArray()) {
			Object array = java.lang.reflect.Array.newInstance(attribute.javaElementType(), decoded.size());
			for (int i = 0; i < decoded.size(); i++) {
				java.lang.reflect.Array.set(array, i, decoded.get(i));
			}
			return array;
		}
		return decoded;
	}

	private Object read(Object source, Attribute attribute) {
		try {
			attribute.reader().setAccessible(true);
			return attribute.reader().invoke(source);
		} catch (ReflectiveOperationException e) {
			throw new PlsqlMappingException("failed to read " + attribute.javaName()
					+ " of " + javaType.getName() + ": " + e.getMessage());
		}
	}
}
