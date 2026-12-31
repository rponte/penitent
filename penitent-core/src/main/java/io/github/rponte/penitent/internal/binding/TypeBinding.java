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
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.binding.JavaProperties.JavaProperty;
import io.github.rponte.penitent.internal.convert.Direction;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleTypeDescription;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.CompositeType;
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
	 * An attribute of the composite type, already resolved to how it is read and written in Java.
	 *
	 * <p>{@code nested} is the binding of a composite attribute, or of a collection attribute's element, built with
	 * this one, all the way down (#178): a class that does not fit a nested type is refused on the method's first
	 * call, whatever the values, as {@code validate} refuses it. The tree is finite: Oracle refuses a type that holds
	 * itself other than through a {@code REF} ({@code PLS-00318}, {@code ORA-04055}), and Penitent does not follow a
	 * {@code REF}.
	 *
	 * <p>{@code description} is what the attribute is, which decides how it crosses over (#611): a scalar as is, a
	 * composite as a nested {@link Struct}, or a collection as a {@link java.sql.Array}. These are the three the
	 * dictionary distinguishes, and the distinction matters: treating a collection as a composite yields
	 * {@code ORA-17060}, and the reverse, a failed cast. {@code type} is a scalar's type, or a collection's element's,
	 * resolved once.
	 *
	 * <p>{@code javaElementType} only applies to a collection: it is the {@code T} of a
	 * {@code List<T>} or {@code T[]} declared in Java, because the dictionary gives the element's
	 * Oracle type but not the Java class it should land in; of a collection of collections, the innermost one's, as
	 * {@code type} is (#612), and {@code genericType}, what Java declares, says each level's {@code List} or array.
	 */
	record Attribute(int attrNo, String oracleName, String oracleType, String javaName, Class<?> javaType,
			Class<?> javaElementType, Method reader, Method writer, BooleanStrategy conversion, OracleTypeDescription description,
			AppliedConverter converter, TypeBinding nested, OracleScalar scalar, Where.Attribute where, OracleType type,
			ArrayBinder array, java.lang.reflect.Type genericType) {

		/** The same attribute, with the binding of its composite, or of its collection's element. */
		Attribute with(TypeBinding binding) {
			return new Attribute(attrNo, oracleName, oracleType, javaName, javaType, javaElementType, reader, writer,
					conversion, description, converter, binding, scalar, where, type, array, genericType);
		}

		/** The same attribute, a collection, with the binder that writes its elements (#614). */
		Attribute with(ArrayBinder binder) {
			return new Attribute(attrNo, oracleName, oracleType, javaName, javaType, javaElementType, reader, writer,
					conversion, description, converter, nested, scalar, where, type, binder, genericType);
		}

		boolean isComposite() {
			return description instanceof CompositeType;
		}

		boolean isCollection() {
			return description instanceof CollectionType;
		}

		/** The collection it is, or {@code null}. */
		CollectionType collection() {
			return description instanceof CollectionType collection ? collection : null;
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
	/** The walk of a value of this type, into a {@code Struct} and back (#627). */
	private final StructBinder binder;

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
		// the walk of a value, made once with the binding, its nested ones in place (#627)
		this.binder = new StructBinder(this, javaType, type, attributes, attributeNames.size(), recordConstructor, empty);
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
			// the element's type, resolved once with the binding: a block's call runs this each time (#598)
			// a collection of BOOLEAN, which drivers before 23 send wrong (#224); a package's goes through lists on
			// 11.2, which send a BOOLEAN as a number, whatever the driver (#452, #733)
			if (attribute.collection() != null && attribute.type().declared().isBoolean()
					&& !(attribute.collection().inPackage() && !driver.bindsPackageTypes())) {
				driver.requireBooleanElementsSent(where(attribute), attribute.collection().bindName());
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
		// the types the binding holds, as a block's call runs this each time (#598)
		OracleType target = attribute.type();
		if (attribute.isCollection()) {
			sent = attribute.converter() != null ? attribute.converter().databaseType() : attribute.javaElementType();
		}
		String refusal = target.refusal(sent, Direction.SENT);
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
	void requireNotNullFilled(Object[] values, Connection connection) {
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
	void requireNullable(Where where, Connection connection) {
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
	public static void requireRecordNullable(Where where, CompositeType type, Set<String> notNull) {
		if (notNull.isEmpty()) {
			return;
		}
		List<String> fields = List.copyOf(notNull);
		throw new PlsqlMappingException(where.shown() + " is null, which Penitent sends as a " + type.qualifiedBindName()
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
	 * never runs to have its result refused, and by {@code validate}. So is each field that is a package collection of
	 * a schema's type, which the driver cannot describe when the type was evolved (#653).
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
			if (attribute.collection() != null) {
				// a package collection of an evolved type (#653), a converter's field too, which the call still builds
				PackageCollections.requireDescribable(attribute.collection(), where(attribute), true, connection, types);
			}
			if (attribute.nested() != null) {
				attribute.nested().requireDescribable(connection, seen);
			}
		}
	}

	/** Whether the driver describes the type: {@code null} if it fails otherwise, which says neither. */
	private Boolean describes(Connection connection) {
		if (Structs.heldLocally(connection, type)) {
			// the driver binds none on 11.2: the call's block sends it field by field, and Oracle checks each (#452)
			return true;
		}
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
	private static String where(Attribute attribute) {
		return attribute.where().shown();
	}

	/**
	 * Fails if the class ignores attributes, with {@link PlsqlIgnoreAttributes}, and does not declare
	 * {@code writesNull}: writing it would send {@code NULL} in them, which a routine that writes from the value, as
	 * {@code UPDATE ... SET ROW}, would store, emptying them, without a word (#178).
	 */
	void requireWritable() {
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

	/** Every attribute of the type, in Oracle's order, the ones the class ignores included. */
	List<String> attributeNames() {
		return attributeNames;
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
			// a collection of collections, level by level, as a parameter is (#612): its element is the innermost one's
			Class<?> elementType = property.elementType();
			if (attr.description() instanceof CollectionType collection && collection.collectionElement() != null) {
				java.lang.reflect.Type levels = RoutineMetadata.elementTypeOf(property.genericType());
				String nesting = levels == null ? null : RoutineValidation.nestingRefusal(collection, levels);
				if (nesting != null) {
					throw new PlsqlMappingException(attr.name() + " of " + oracleType + ": " + nesting);
				}
				elementType = levels == null ? null : innermostClassOf(levels);
				String converted = ConverterLookup.nestedRefusal(converters, property.annotation(PlsqlConvert.class),
						property.genericType());
				if (converted != null) {
					throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is " + collection.bindName()
							+ ", a collection of collections, and " + javaType.getSimpleName() + "." + property.name()
							+ " has a converter: " + converted);
				}
			}
			if (attr.description() instanceof CollectionType collection
					&& java.util.Map.class.isAssignableFrom(property.type())) {
				elementType = keyedElementOf(attr, collection, oracleType, property);
			}
			if (attr.description() instanceof CollectionType && elementType == null) {
				throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is a collection ("
						+ attr.typeName() + "), but " + javaType.getSimpleName() + "." + property.name()
						+ " is " + property.type().getSimpleName()
						+ "; declare List<T> or T[] to state the element type");
			}
			AppliedConverter applied = ConverterLookup.find(converters, property.annotation(PlsqlConvert.class),
					property.type(), elementType, javaType.getSimpleName() + "." + property.name());
			requireConverterToFit(applied, attr, oracleType, javaType, property);
			Class<?> sent = applied == null ? null : applied.databaseType();
			if (applied == null) {
				requireNotObject(attr, type, javaType, property);
			}
			if (attr.description() instanceof CollectionType collection && collection.indexBy() != null) {
				String indexByRefusal = RoutineValidation.indexByRefusal(sent != null ? sent : elementType,
						collection.elementTypeName());
				if (indexByRefusal != null) {
					throw new PlsqlMappingException(attr.name() + " of " + oracleType + ": " + indexByRefusal);
				}
			}
			String refusal = attr.description() instanceof CollectionType collection
					? elementType == null ? null
							: OracleType.of(elementScalar(collection)).timeZoneRefusal(sent != null ? sent : elementType)
					: OracleType.of(OracleScalar.of(attr.typeName()))
							.timeZoneRefusal(sent != null ? sent : property.type());
			if (refusal != null) {
				throw new PlsqlMappingException(attr.name() + " of " + oracleType + " is " + attr.typeName() + ", and "
						+ javaType.getSimpleName() + "." + property.name() + ": " + refusal);
			}
			// a type Penitent does not carry, which was written as its toString() (#206); a date or a time for a
			// text (#199): refused as the binding is made, since it writes and reads the attribute
			boolean ofCollection = attr.description() instanceof CollectionType;
			boolean scalarElements = ofCollection && ((CollectionType) attr.description()).innermost().holdsScalars();
			String unknown = attr.description() instanceof OracleScalar
					? TextConversions.unknownRefusal(new OracleScalar(attr.typeName(), null, null, null),
							sent != null ? sent : property.type(), ConverterLookup.javaTypes(converters))
					: scalarElements && elementType != null
							? TextConversions.unknownRefusal(elementScalar((CollectionType) attr.description()),
									sent != null ? sent : elementType, ConverterLookup.javaTypes(converters))
							: null;
			if (unknown != null) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is "
						+ (ofCollection ? "a collection whose element is " : "") + unknown);
			}
			// a LONG RAW field of a RECORD, which no class can map (#124): an OBJECT type cannot have one
			if (attr.description() instanceof OracleScalar && OracleScalar.of(attr.typeName()).isLongRaw()) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is a LONG RAW, which"
						+ " Oracle does not carry in a RECORD: read, it fails with ORA-00600 on the server, and sent,"
						+ " with ORA-17072 in the driver; declare the field a RAW(32767) or a BLOB");
			}
			String textRefusal = ofCollection
					? OracleType.of(elementScalar((CollectionType) attr.description()))
							.refusal(sent != null ? sent : elementType, Direction.BOTH_WAYS)
					: OracleType.of(new OracleScalar(attr.typeName(), null, null, null))
							.refusal(sent != null ? sent : property.type(), Direction.BOTH_WAYS);
			if (textRefusal != null) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName()
						+ "." + property.name() + " maps, is " + (ofCollection ? "a collection whose element is " : "")
						+ textRefusal);
			}
			// a LONG field of a RECORD before 18c (#341): Oracle 12.2 carried 100 bytes, and from 255 on, read, failed
			// with ORA-00600 [kopp2pic661] and ORA-07445, which closed the connection, and sent, with ORA-17072
			if (attr.description() instanceof OracleScalar && OracleScalar.of(attr.typeName()).isLong()
					&& !dictionary.dialect().carriesLongInRecord()) {
				throw new PlsqlMappingException(attr.name() + " of " + type.qualifiedBindName().replace("\"", "")
						+ ", which " + javaType.getSimpleName() + "." + property.name() + " maps, is a LONG, which"
						+ " Oracle before 18c does not carry in a RECORD: read, from a few hundred bytes on, it fails"
						+ " with ORA-00600 on the server, which closes the connection, and sent, with ORA-17072 in the"
						+ " driver; declare the field a VARCHAR2(32767) or a CLOB");
			}
			bound.add(new Attribute(attr.attrNo(), attr.name(), attr.typeName(), property.name(), property.type(),
					elementType, property.reader(), property.writer(),
					conversionOf(attr, property.annotation(PlsqlBoolean.class), type.qualifiedBindName().replace("\"", "")),
					attr.description(), applied, null, attr.scalar(),
					new Where.Attribute(attr.name(), type.qualifiedBindName().replace("\"", "")),
					attr.description() instanceof CollectionType collection ? OracleType.of(elementScalar(collection))
							: attr.scalar() == null ? null : OracleType.of(attr.scalar()), null, property.genericType()));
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
		if (attribute.description() instanceof CompositeType composite) {
			return of(types, dictionary, attribute.javaType(), composite, converters, depth + 1);
		}
		if (attribute.collection() != null && attribute.collection().innermost().compositeElement() != null
				&& attribute.javaElementType() != null) {
			return of(types, dictionary, attribute.javaElementType(),
					attribute.collection().innermost().compositeElement(), converters, depth + 1);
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
		if (object && attr.description() instanceof CompositeType composite) {
			throw new PlsqlMappingException(maps + composite.bindName().replace("\"", "") + ", "
					+ RoutineValidation.compositeNotObject(declared));
		}
		if (object && attr.description() instanceof OracleScalar) {
			OracleScalar scalar = new OracleScalar(attr.typeName(), null, null, null);
			throw new PlsqlMappingException(maps + RoutineValidation.scalarNotObject(scalar.shown(), scalar,
					declared));
		}
		if (RoutineValidation.isObject(RoutineMetadata.elementTypeOf(declared))
				&& attr.description() instanceof CollectionType collection && collection.holdsScalars()) {
			OracleScalar element = elementScalar(collection);
			throw new PlsqlMappingException(maps + collection.bindName().replace("\"", "") + ", a collection of "
					+ element.shown() + ", " + RoutineValidation.elementNotObject(element,
							RoutineValidation.simpleNameOf(property.genericType())));
		}
	}

	/** A composite attribute has its own attributes, and the converter applies to those. */
	private static void requireConverterToFit(AppliedConverter applied, OracleAttribute attr, String oracleType,
			Class<?> javaType, JavaProperty property) {
		if (applied == null) {
			return;
		}
		boolean fits = attr.description() instanceof CollectionType collection
				? applied.elementWise() && collection.compositeElement() == null
				: !(attr.description() instanceof CompositeType) && !applied.elementWise();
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

	private record OracleAttribute(int attrNo, String name, String typeName, OracleTypeDescription description,
			Integer precision,
			Integer scale, Integer length, String charUsed) {

		/** The scalar it is, with its declared length (#431). */
		OracleScalar scalar() {
			return new OracleScalar(typeName, null, precision, scale, length, charUsed);
		}

		/** An ignored {@code XMLTYPE}, the only one there is: any other is refused as the attributes are read. */
		boolean isXmlType() {
			return XML_TYPE_NAME.equals(typeName);
		}
	}

	/**
	 * The same order as for a parameter: the dictionary BOOLEAN, the annotation, then the dictionary type; for a
	 * collection, its element's type (#197). A type that is neither a number nor a text leaves the literals to the value
	 * read: a number's are {@code 1} and {@code 0}.
	 */
	private static BooleanStrategy conversionOf(OracleAttribute attribute, PlsqlBoolean annotation, String typeName) {
		boolean ofCollection = attribute.description() instanceof CollectionType;
		OracleScalar scalar = attribute.description() instanceof CollectionType collection ? elementScalar(collection)
				: attribute.scalar();
		String blanks = BooleanStrategy.blanksRefusal(annotation);
		if (blanks != null) {
			// on any type (#554)
			throw new PlsqlMappingException(attribute.name() + " of " + typeName + ": " + blanks);
		}
		if (scalar == null) {
			// a composite's, which takes no flag
			return null;
		}
		try {
			return BooleanStrategy.of(scalar, annotation);
		} catch (ScalarCodec.ConversionException e) {
			// a number's literal that is not a number (#197)
			throw new PlsqlMappingException(attribute.name() + " of " + typeName + " is "
					+ (ofCollection ? "a collection whose element is " : "") + scalar.type() + ", and " + e.getMessage(),
					e);
		}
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
					descriptionOf(types, dictionary, type.schema(), attribute.typePackage(), attribute.typeOwner(),
							attribute.typeName(), new OracleScalar(attribute.typeName(), null, attribute.precision(),
									attribute.scale(), attribute.length(), attribute.charUsed())),
					attribute.precision(), attribute.scale(), attribute.length(), attribute.charUsed()));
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
	 * The fields of {@code type}, a RECORD or a {@code %ROWTYPE}, as {@code RecordFields} sends them one by one where
	 * the driver binds no type a package declares, Oracle 11.2 (#452): a nested RECORD by its own fields, an OBJECT as a
	 * whole, which the driver binds. Refused, naming the field, if one of them is not carried so: a collection, which
	 * phase 3 of #452 carries, a cursor's {@code %ROWTYPE}, a {@code REF}, an {@code XMLTYPE} or a type no JDBC type
	 * binds, as {@code JSON} or {@code LONG RAW}.
	 */
	public static List<io.github.rponte.penitent.internal.driver.RecordFields.Field> fieldsOf(TypeDescriptions types,
			Dictionary dictionary, CompositeType type) {
		List<io.github.rponte.penitent.internal.driver.RecordFields.Field> fields = new java.util.ArrayList<>();
		for (Dictionary.Attribute attribute : types.composite(type, dictionary).attributes()) {
			String name = "\"" + attribute.name().replace("\"", "\"\"") + "\"";
			if (attribute.isRef() || attribute.isXmlType()) {
				throw notFieldByField(type, attribute, attribute.isRef() ? "a REF" : "an XMLTYPE");
			}
			OracleTypeDescription description = descriptionOf(types, dictionary, type.schema(), attribute.typePackage(),
					attribute.typeOwner(), attribute.typeName(), new OracleScalar(attribute.typeName(), null,
							attribute.precision(), attribute.scale(), attribute.length(), attribute.charUsed()));
			if (description instanceof CompositeType composite) {
				if (composite.kind() == CompositeType.Kind.OBJECT) {
					fields.add(io.github.rponte.penitent.internal.driver.RecordFields.Field.scalar(name,
							composite.qualifiedBindName(), java.sql.Types.STRUCT, false));
				} else if (composite.isCursorRowtype()) {
					throw notFieldByField(type, attribute, "a cursor's %ROWTYPE");
				} else {
					fields.add(io.github.rponte.penitent.internal.driver.RecordFields.Field.record(name,
							composite.qualifiedBindName(), fieldsOf(types, dictionary, composite)));
				}
			} else if (description instanceof OracleScalar scalar) {
				Integer sqlType = fieldSqlTypeOf(scalar);
				if (sqlType == null) {
					throw notFieldByField(type, attribute, attribute.typeName());
				}
				fields.add(io.github.rponte.penitent.internal.driver.RecordFields.Field.scalar(name,
						attribute.typeName(), sqlType, scalar.isBoolean()));
			} else {
				throw notFieldByField(type, attribute, "a collection, " + attribute.typeName());
			}
		}
		return fields;
	}

	/**
	 * The carrier of {@code collection}, a {@code TABLE OF} or a {@code VARRAY} a package declares, where the driver
	 * binds no such type, Oracle 11.2 (#452): through lists the driver binds, its elements whole, a RECORD's by its
	 * fields, a collection's by its count and its own elements, an {@code INDEX BY}'s with their keys (#679), at any
	 * depth. Refused, naming where, if it holds what no list holds: a {@code LOB}, a cursor's {@code %ROWTYPE}.
	 *
	 * @param type the collection, as PL/SQL declares a variable of it
	 * @param what the argument, as {@code P_VALUE of OWNER.PKG.F}
	 */
	public static io.github.rponte.penitent.internal.driver.CollectionLists listsOf(TypeDescriptions types,
			Dictionary dictionary, CollectionType collection, String type, String what) {
		io.github.rponte.penitent.internal.driver.CollectionLists.Node node = nodeOf(types, dictionary, collection,
				collection.bindName().replace("\"", ""));
		io.github.rponte.penitent.internal.driver.CollectionLists.Unheld unheld =
				io.github.rponte.penitent.internal.driver.CollectionLists.unheld(node);
		if (unheld != null) {
			throw new PlsqlMappingException(what + " is " + collection.bindName().replace("\"", "") + ", a collection"
					+ " a package declares, which Oracle 11.2's driver does not bind, and Penitent sends through lists"
					+ " the driver binds (#452): " + unheld.what() + ", which no list holds; declare it with a type of"
					+ " the schema, CREATE TYPE ... AS TABLE OF, which the driver binds");
		}
		return new io.github.rponte.penitent.internal.driver.CollectionLists(type, node, what);
	}

	/**
	 * The carrier of {@code type}, a RECORD or a {@code %ROWTYPE}, where the driver binds no type a package declares,
	 * Oracle 11.2 (#452): field by field, or, holding a collection, through lists the driver binds, as a collection is.
	 */
	public static io.github.rponte.penitent.internal.driver.BlockCarrier recordCarrierOf(TypeDescriptions types,
			Dictionary dictionary, CompositeType type, String what) {
		io.github.rponte.penitent.internal.driver.CollectionLists.Node node = nodeOf(types, dictionary, type,
				type.qualifiedBindName().replace("\"", ""));
		if (!io.github.rponte.penitent.internal.driver.CollectionLists.holdsCollection(node)) {
			return new io.github.rponte.penitent.internal.driver.RecordFields(type.qualifiedBindName(),
					type.qualifiedBindName(), fieldsOf(types, dictionary, type));
		}
		io.github.rponte.penitent.internal.driver.CollectionLists.Unheld unheld =
				io.github.rponte.penitent.internal.driver.CollectionLists.unheld(node);
		if (unheld != null) {
			throw new PlsqlMappingException(what + " is " + type.qualifiedBindName().replace("\"", "") + ", which"
					+ " Oracle 11.2's driver does not bind, and Penitent sends through lists the driver binds, as it"
					+ " holds a collection (#452): " + unheld.what() + ", which no list holds");
		}
		return new io.github.rponte.penitent.internal.driver.CollectionLists(type.qualifiedBindName(), node, what);
	}

	/** {@code description}, at {@code path}, as the lists carry it. */
	private static io.github.rponte.penitent.internal.driver.CollectionLists.Node nodeOf(TypeDescriptions types,
			Dictionary dictionary, OracleTypeDescription description, String path) {
		if (description instanceof OracleScalar scalar) {
			Integer sqlType = fieldSqlTypeOf(scalar);
			io.github.rponte.penitent.internal.driver.CollectionLists.Kind kind = sqlType == null ? null
					: io.github.rponte.penitent.internal.driver.CollectionLists.Kind.of(sqlType, scalar.isBoolean());
			return kind == null
					? new io.github.rponte.penitent.internal.driver.CollectionLists.Unheld(path + " is " + scalar.type())
					: new io.github.rponte.penitent.internal.driver.CollectionLists.Scalar(kind);
		}
		if (description instanceof CollectionType collection) {
			OracleTypeDescription element = collection.scalar() != null ? collection.scalar()
					: collection.compositeElement() != null ? collection.compositeElement()
					: collection.collectionElement();
			// an INDEX BY at its keys, a number's or a text's (#679)
			io.github.rponte.penitent.internal.driver.CollectionLists.Kind key = collection.indexBy() == null ? null
					: collection.indexBy().contains("CHAR")
							? io.github.rponte.penitent.internal.driver.CollectionLists.Kind.TEXT
							: io.github.rponte.penitent.internal.driver.CollectionLists.Kind.NUMBER;
			return new io.github.rponte.penitent.internal.driver.CollectionLists.Collection(collection.bindName(),
					nodeOf(types, dictionary, element, path + "'s element"), key, collection.indexBy());
		}
		CompositeType composite = (CompositeType) description;
		if (composite.isCursorRowtype()) {
			return new io.github.rponte.penitent.internal.driver.CollectionLists.Unheld(path + " is a cursor's"
					+ " %ROWTYPE");
		}
		List<String> names = new java.util.ArrayList<>();
		List<io.github.rponte.penitent.internal.driver.CollectionLists.Node> fields = new java.util.ArrayList<>();
		for (Dictionary.Attribute attribute : types.composite(composite, dictionary).attributes()) {
			names.add("\"" + attribute.name().replace("\"", "\"\"") + "\"");
			String field = path + "." + attribute.name();
			if (attribute.isRef() || attribute.isXmlType()) {
				fields.add(new io.github.rponte.penitent.internal.driver.CollectionLists.Unheld(field + " is "
						+ (attribute.isRef() ? "a REF" : "an XMLTYPE")));
				continue;
			}
			fields.add(nodeOf(types, dictionary, descriptionOf(types, dictionary, composite.schema(),
					attribute.typePackage(), attribute.typeOwner(), attribute.typeName(),
					new OracleScalar(attribute.typeName(), null, attribute.precision(), attribute.scale(),
							attribute.length(), attribute.charUsed())),
					field));
		}
		// an OBJECT by its attributes, made with its attribute-value constructor where it is not NULL
		return composite.kind() == CompositeType.Kind.OBJECT
				? new io.github.rponte.penitent.internal.driver.CollectionLists.ObjectType(
						composite.qualifiedBindName(), names, fields)
				: new io.github.rponte.penitent.internal.driver.CollectionLists.Record(composite.qualifiedBindName(),
						names, fields);
	}

	/**
	 * The JDBC type a field of {@code scalar} is bound and read with, field by field, by its family, whichever spelling
	 * its view gives, as {@code PL/SQL BINARY INTEGER} or {@code TIMESTAMP(6) WITH TZ}; a {@code BOOLEAN} as a number;
	 * a date and a timestamp read back as the driver's own types, as a {@code Struct}'s attributes are; or {@code null}.
	 */
	public static Integer fieldSqlTypeOf(OracleScalar scalar) {
		if (scalar.isBoolean() || scalar.isNumber() && !scalar.isBinaryFloatingPoint()) {
			return java.sql.Types.NUMERIC;
		}
		if (scalar.isBinaryFloatingPoint()) {
			return scalar.isBinaryFloat() ? io.github.rponte.penitent.internal.convert.SqlTypes.BINARY_FLOAT
					: io.github.rponte.penitent.internal.convert.SqlTypes.BINARY_DOUBLE;
		}
		if (scalar.isClob()) {
			return scalar.isInNationalSet() ? java.sql.Types.NCLOB : java.sql.Types.CLOB;
		}
		if (scalar.isBlob()) {
			return java.sql.Types.BLOB;
		}
		if (scalar.isLong() || scalar.isLongRaw()) {
			return null;
		}
		if (scalar.isText()) {
			return scalar.isNationalText() ? java.sql.Types.NVARCHAR : java.sql.Types.VARCHAR;
		}
		if (scalar.isRowid()) {
			return java.sql.Types.VARCHAR;
		}
		if (scalar.isRaw()) {
			return java.sql.Types.BINARY;
		}
		if (scalar.isDateTime()) {
			String name = scalar.type().toUpperCase(java.util.Locale.ROOT);
			return name.contains(" LOCAL ") ? io.github.rponte.penitent.internal.convert.SqlTypes.TIMESTAMPLTZ
					: name.contains(" WITH ") ? io.github.rponte.penitent.internal.convert.SqlTypes.TIMESTAMPTZ
					: name.startsWith("TIMESTAMP") ? java.sql.Types.TIMESTAMP : java.sql.Types.DATE;
		}
		if (scalar.isDayToSecond()) {
			return io.github.rponte.penitent.internal.convert.SqlTypes.INTERVALDS;
		}
		if (scalar.isYearToMonth()) {
			return io.github.rponte.penitent.internal.convert.SqlTypes.INTERVALYM;
		}
		return null;
	}

	private static PlsqlMappingException notFieldByField(CompositeType type, Dictionary.Attribute attribute,
			String what) {
		return new PlsqlMappingException(type.qualifiedBindName().replace("\"", "") + " goes field by field on Oracle"
				+ " 11.2, whose driver binds no type a package declares, and its field " + attribute.name() + " is " + what
				+ ", which Penitent does not send so yet (#452)");
	}

	/**
	 * What an attribute is, decided by the dictionary's {@code typecode}: a scalar, {@code scalar}; a composite; or a
	 * collection.
	 *
	 * <p>Without an owner, it is a scalar. With an owner, it is a user-defined type, and then only the
	 * {@code typecode} says whether it is an OBJECT/RECORD (becomes a {@code Struct}) or a COLLECTION
	 * (becomes an {@code Array}). The type name alone does not tell: {@code VARCHAR2_LIST} and
	 * {@code PERIOD_T} can both be schema-level types in the same schema, and only one of them is a
	 * collection.
	 */
	private static OracleTypeDescription descriptionOf(TypeDescriptions types, Dictionary dictionary, String schema,
			String container, String owner, String typeName, OracleScalar scalar) {

		if (owner == null && container == null) {
			return scalar;
		}

		String typeOwner = owner != null ? owner : schema;
		if (typeName != null && typeName.endsWith(ROWTYPE)) {
			// a cursor's %ROWTYPE has its package, a table's has none (#349, #350)
			return container != null ? CompositeType.cursorRowtype(typeOwner, container, typeName)
					: rowtypeOf(typeOwner, typeName);
		}
		String typecode = typecodeOf(types, dictionary, typeOwner, container, typeName);

		if ("COLLECTION".equals(typecode)) {
			RoutineValidation.requireNotIndexedByText(
					RoutineMetadata.indexByOf(types, dictionary, typeOwner, container, typeName), container, typeName);
			return RoutineMetadata.collectionTypeOf(types, dictionary, typeOwner, container, typeName);
		}
		return container != null
				? new CompositeType(CompositeType.Kind.PLSQL_RECORD, typeOwner, container, typeName,
						container + "." + typeName)
				: new CompositeType(CompositeType.Kind.OBJECT, typeOwner, null, typeName, typeName);
	}

	/**
	 * A collection's element as a scalar, which a binding checks it by: the scalar it holds, or, holding a composite or
	 * a collection, the name the dictionary lists it by, which no scalar's rule takes. Of a collection of collections,
	 * the innermost one's (#612).
	 */
	private static OracleScalar elementScalar(CollectionType collection) {
		CollectionType innermost = collection.innermost();
		return innermost.scalar() != null ? innermost.scalar() : OracleScalar.of(innermost.elementTypeName());
	}

	/** The class of the innermost element of {@code levels}, a Java element that may be a {@code List} or an array. */
	private static Class<?> innermostClassOf(java.lang.reflect.Type levels) {
		java.lang.reflect.Type element = levels;
		while (RoutineMetadata.elementTypeOf(element) != null) {
			element = RoutineMetadata.elementTypeOf(element);
		}
		return element instanceof Class<?> c ? c : null;
	}

	/**
	 * The {@code V} of a {@code Map<Integer, V>} that {@code property} declares for {@code attr}, an {@code INDEX BY}
	 * field read and sent with its keys (#227), as a parameter is: refused for a collection that is not an
	 * {@code INDEX BY}, keys that are not {@code Integer}, and another {@code Map} than {@code Map}, {@code SortedMap}
	 * or {@code TreeMap}, which it is read into.
	 */
	private static Class<?> keyedElementOf(OracleAttribute attr, CollectionType collection, String oracleType,
			JavaProperty property) {
		String what = attr.name() + " of " + oracleType;
		if (collection.indexBy() == null) {
			throw new PlsqlMappingException(what + " is " + collection.bindName().replace("\"", "")
					+ ", a collection that is not an INDEX BY, which has no keys for a Map; declare List<T>");
		}
		Class<?> raw = property.type();
		if (raw != java.util.Map.class && raw != java.util.SortedMap.class && raw != java.util.TreeMap.class) {
			throw new PlsqlMappingException(what + " is INDEX BY, which is read with its keys into a LinkedHashMap, in"
					+ " their order, or a TreeMap: declare Map<Integer, V>, or SortedMap<Integer, V>, not "
					+ raw.getSimpleName());
		}
		java.lang.reflect.Type[] arguments = property.genericType() instanceof java.lang.reflect.ParameterizedType p
				? p.getActualTypeArguments()
				: new java.lang.reflect.Type[0];
		if (arguments.length != 2 || arguments[0] != Integer.class) {
			throw new PlsqlMappingException(what + " is INDEX BY PLS_INTEGER, whose keys are Integer, not "
					+ (arguments.length == 2 ? RoutineValidation.simpleNameOf(arguments[0]) : "undeclared")
					+ ": declare Map<Integer, V>");
		}
		return arguments[1] instanceof Class<?> value ? value : null;
	}

	private static final String ROWTYPE = "%ROWTYPE";

	/**
	 * An attribute of a table's or a view's {@code %ROWTYPE}, which the dictionary names {@code TABLE%ROWTYPE} with the
	 * table's owner, as it names a collection's element: read as the table's columns, as the element is (#349).
	 */
	private static CompositeType rowtypeOf(String owner, String typeName) {
		String table = typeName.substring(0, typeName.length() - ROWTYPE.length());
		return new CompositeType(CompositeType.Kind.ROWTYPE, owner, null, table, typeName);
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

	// --- conversion: the walk of a value, its StructBinder's (#627) ------------------------------

	/**
	 * Java → {@link Struct}, with the attributes in the order Oracle declares them, on {@code connection}, whose
	 * {@code session} the call already has: a struct does not look it up again, nor each one it holds (#633).
	 */
	public Struct toStruct(Object source, Connection connection, Session session) throws SQLException {
		return binder.toStruct(source, connection, session, false);
	}

	/**
	 * As {@link #toStruct(Object, Connection, Session)}; if {@code asOutput}, as a routine's output, the value a stub of
	 * {@code penitent-test} answers with, returned or set in an {@code OUT}: read by whoever called the routine, never
	 * written from, so a class that ignores attributes is not refused, at any depth, and they go {@code NULL} (#178).
	 */
	public Struct toStruct(Object source, Connection connection, Session session, boolean asOutput)
			throws SQLException {
		return binder.toStruct(source, connection, session, asOutput);
	}

	/**
	 * This type with every field {@code NULL}, sent where Java has {@code null} for it as a field or an element, or
	 * {@code null} for an OBJECT, which PL/SQL holds as {@code NULL} itself: see {@link EmptyRecord}.
	 */
	Struct emptyStruct(Connection connection) throws SQLException {
		return binder.emptyStruct(connection);
	}

	/** {@link Struct} → Java, the class's record or bean. */
	public Object fromStruct(Struct struct, Connection connection) throws SQLException {
		return binder.fromStruct(struct, connection);
	}
}
