package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.binding.JavaProperties;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.binding.TypeBinding;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.ReturnType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineValidation;

/**
 * Anonymous block: parameters by <b>name</b>, not by position, and no dictionary lookup, since a
 * block has no signature there. See {@link PlsqlBlock}.
 */
final class BlockCall {

	private final TypeCache types;
	private final ValueEncoder encoder;
	private final ValueDecoder decoder;

	/** Per instance, for the same reason as {@link TypeCache}. */
	private final Map<Method, BlockMetadata> blocks = new ConcurrentHashMap<>();

	BlockCall(TypeCache types, ValueEncoder encoder, ValueDecoder decoder) {
		this.types = types;
		this.encoder = encoder;
		this.decoder = decoder;
	}

	/**
	 * A block has no signature in the dictionary, so there is nothing to check against it: what can
	 * be checked before the call is the block itself, its placeholders against the method's parameters.
	 */
	void validate(Method method, PlsqlBlock block) {
		metadataOf(method, block);
		requireCarried(method);
	}

	private BlockMetadata metadataOf(Method method, PlsqlBlock block) {
		return blocks.computeIfAbsent(method, m -> withResultTypeOfClass(m, BlockMetadata.of(m, block)));
	}

	/**
	 * A composite {@code :result} without {@code resultType} takes its type from {@code @PlsqlType} on its class, as a
	 * parameter does, and one that nothing types is refused, as a parameter is (#312): sent as text, it failed in the
	 * database with {@code PLS-00382}. A cursor and a collection are left as they were: a cursor needs no type, and an
	 * element's class does not name its collection.
	 */
	private BlockMetadata withResultTypeOfClass(Method method, BlockMetadata metadata) {
		if (metadata.resultPosition() < 0 || metadata.cursorResult() || !metadata.resultType().isBlank()) {
			return metadata;
		}
		AppliedConverter applied = RoutineMetadata.converterOfReturn(method, types.converters());
		Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method) : applied.databaseType();
		if (!JavaProperties.isComposite(received)) {
			return metadata;
		}
		PlsqlType onClass = received.getAnnotation(PlsqlType.class);
		if (onClass == null) {
			throw new PlsqlMappingException(":result is " + received.getSimpleName() + ", a composite; in a block,"
					+ " declare its Oracle type with resultType, as in resultType = \"ADDRESS_T\", or with @PlsqlType"
					+ " on " + received.getSimpleName());
		}
		return metadata.withResultType(onClass.value());
	}

	/**
	 * A JDK type Penitent does not carry, as a {@code LocalTime}, bound or returned without a converter, refused
	 * before the call (#204): a block has no Oracle type to check it against, and the driver sent a time of day with a
	 * date it made up, {@code 1970-01-01}, and a {@code :result} was read from the session's text after the call. A
	 * class of the application's is a composite, which {@code @PlsqlType} declares.
	 *
	 * <p>A {@code Map} is refused too, without a converter (#286): it could be JSON text, a {@code JSON} value or
	 * something else, and guessing which is not the library's to do. Sent, it failed in the driver with
	 * {@code ORA-17004}; read, it failed to convert after the block had run.
	 */
	private void requireCarried(Method method) {
		for (java.lang.reflect.Parameter parameter : method.getParameters()) {
			AppliedConverter applied = ConverterLookup.find(types.converters(),
					parameter.getAnnotation(PlsqlConvert.class), parameter.getType(),
					RoutineMetadata.elementClassOf(parameter.getParameterizedType()), "parameter " + parameter.getName());
			Class<?> sent = applied == null || applied.elementWise() ? parameter.getType() : applied.databaseType();
			if (parameter.getAnnotation(PlsqlType.class) == null && Map.class.isAssignableFrom(sent)) {
				String name = BlockMetadata.nameOf(method, parameter);
				throw new PlsqlMappingException("parameter " + name + " is " + articled(sent) + ", which says nothing of"
						+ " the Oracle type it is, and a block has no dictionary to say it: declare a String, with the JSON"
						+ " text, and convert it in the block, as in json_object_t(:" + name + "), or declare a converter,"
						+ " with @PlsqlConvert");
			}
			if (parameter.getAnnotation(PlsqlType.class) == null && isUncarriedJdkType(sent)) {
				throw new PlsqlMappingException("parameter " + BlockMetadata.nameOf(method, parameter) + " is "
						+ articled(sent) + ", which is not a type Penitent carries: declare a converter, with"
						+ " @PlsqlConvert, to one it carries, as PlsqlConverter<" + sent.getSimpleName()
						+ ", LocalDateTime>");
			}
		}
		if (ReturnType.of(method) != void.class) {
			AppliedConverter applied = RoutineMetadata.converterOfReturn(method, types.converters());
			Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method)
					: applied.databaseType();
			if (Map.class.isAssignableFrom(received)) {
				throw new PlsqlMappingException(":result is " + articled(received) + ", which says nothing of the Oracle"
						+ " type it is, and a block has no dictionary to say it: declare a String, assign the JSON text to"
						+ " :result, as in :result := o.to_clob, and read the map from it, or declare a converter, with"
						+ " @PlsqlConvert");
			}
			if (isUncarriedJdkType(received)) {
				throw new PlsqlMappingException(":result is " + articled(received) + ", which is not a type Penitent"
						+ " carries: declare a converter, with @PlsqlConvert, to one it carries, as PlsqlConverter<"
						+ received.getSimpleName() + ", LocalDateTime>");
			}
		}
	}

	private static boolean isUncarriedJdkType(Class<?> type) {
		String name = type.getName();
		return (name.startsWith("java.") || name.startsWith("javax.")) && !ScalarCodec.isCarried(type)
				&& !Collection.class.isAssignableFrom(type) && !Map.class.isAssignableFrom(type) && !type.isArray();
	}

	private static String articled(Class<?> type) {
		String name = type.getSimpleName();
		return ("AEIOU".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
	}

	Object call(Method method, PlsqlBlock block, Object[] args, Connection connection) {
		BlockMetadata metadata = metadataOf(method, block);
		requireCarried(method);

		Map<String, Object> byName = new java.util.LinkedHashMap<>();
		Map<String, java.lang.reflect.Parameter> parametersByName = new java.util.HashMap<>();
		java.lang.reflect.Parameter[] parameters = method.getParameters();
		for (int i = 0; i < parameters.length; i++) {
			String name = BlockMetadata.nameOf(method, parameters[i]);
			byName.put(name, args[i]);
			parametersByName.put(name, parameters[i]);
		}

		boolean expectsResult = ReturnType.of(method) != void.class;

		CallLog log = CallLog.block(method, metadata.sql());
		try {
			// one per call: it reads the session's schema once, for the check and the call alike
			SessionTypes sessionTypes = new SessionTypes(connection);
			checkTypes(method, metadata, parameters, sessionTypes, connection);
			Object result = call(method, metadata, byName, parametersByName, expectsResult, sessionTypes, connection,
					log);
			log.completed();
			return result;
		} catch (RuntimeException e) {
			log.failed(e);
			throw e;
		}
	}

	private Object call(Method method, BlockMetadata metadata, Map<String, Object> byName,
			Map<String, java.lang.reflect.Parameter> parametersByName, boolean expectsResult, SessionTypes sessionTypes,
			Connection connection, CallLog log) {
		try (CallableStatement statement = connection.prepareCall(metadata.sql())) {

			List<String> placeholders = metadata.placeholders();
			for (int i = 0; i < placeholders.size(); i++) {
				int position = i + 1;
				try {
					if (position == metadata.resultPosition()) {
						registerResult(statement, position, method, metadata, sessionTypes);
					} else {
						bindParameter(statement, position, placeholders.get(i), byName.get(placeholders.get(i)),
								parametersByName.get(placeholders.get(i)), method, sessionTypes, connection, log);
					}
				} catch (DriverFailure e) {
					// binding: the method, which the message starts with, names the block; otherwise the block
					throw e.inBinding() ? e.ofBinding(":" + placeholders.get(i))
							: e.ofCall(":" + placeholders.get(i) + " of " + blockOf(method), metadata.sql(),
									PlsqlFailure.Phase.PREPARATION);
				}
			}

			log.executing();
			Jdbc.execute(statement, metadata.sql(), blockOf(method));
			if (!expectsResult) {
				return null;
			}
			try {
				Object result = decodeResult(statement, method, metadata, sessionTypes, connection);
				log.result(result);
				return result;
			} catch (ScalarCodec.ConversionException e) {
				throw new PlsqlMappingException(e.getMessage(), e);
			} catch (SQLException e) {
				throw new SqlFailure(metadata.sql(), e, PlsqlFailure.Phase.RESULT);
			} catch (DriverFailure e) {
				throw e.ofCall(blockOf(method), metadata.sql(), PlsqlFailure.Phase.RESULT);
			}
		} catch (SQLException e) {
			throw new SqlFailure(metadata.sql(), e, PlsqlFailure.Phase.PREPARATION);
		} catch (DriverFailure e) {
			// preparing or closing the statement
			throw e.ofCall(blockOf(method), metadata.sql(), e.operation().endsWith(".close") ? PlsqlFailure.Phase.RESULT
					: PlsqlFailure.Phase.PREPARATION);
		}
	}

	/** Which block a failure of the driver was in, for its message: a block has no name of its own. */
	private static String blockOf(Method method) {
		return "the block of " + method.getDeclaringClass().getSimpleName() + "." + method.getName();
	}

	/**
	 * The types a block declares, resolved in the session's schema. The schema is read once per call,
	 * and only if the block declares a type; the resolution itself is cached.
	 */
	private final class SessionTypes {

		private final Connection connection;
		private String schema;

		private SessionTypes(Connection connection) {
			this.connection = connection;
		}

		BlockMetadata.DeclaredType of(String declared) {
			if (schema == null) {
				schema = new Dictionary(connection).currentSchema();
			}
			return types.declaredType(schema, declared, connection);
		}
	}

	/**
	 * Checks, all the way down, the composites the block reads, its {@code resultType}, and the ones it sends, its
	 * parameters' {@code @PlsqlType}, whatever the values: on its first call (#178). A block's {@code validate} reads no
	 * dictionary, so the first call is where its types are checked. Once per method, until the proxy's types are read
	 * again.
	 */
	private void checkTypes(Method method, BlockMetadata metadata, java.lang.reflect.Parameter[] parameters,
			SessionTypes sessionTypes, Connection connection) {
		if (types.checked(method)) {
			return;
		}
		if (!metadata.cursorResult() && !metadata.resultType().isBlank()) {
			bindingsOf(sessionTypes.of(metadata.resultType()), method.getGenericReturnType(), connection);
		}
		for (java.lang.reflect.Parameter parameter : parameters) {
			String declared = declaredTypeOf(parameter, parameter.getType());
			if (declared != null) {
				BlockMetadata.DeclaredType type = sessionTypes.of(declared);
				DriverProfile driver = DriverProfile.of(connection);
				// a collection of BOOLEAN, which drivers before 23 send wrong (#224)
				String refusal = type.collection() != null && type.collection().holdsBooleans()
						? driver.booleanElementsRefusal(type.collection().innermost().bindName())
						: null;
				if (refusal != null) {
					throw new PlsqlMappingException("parameter " + parameter.getName() + ": " + refusal);
				}
				bindingsOf(type, parameter.getParameterizedType(), connection)
						.forEach(binding -> binding.requireSendable(driver));
			}
		}
		types.markChecked(method);
	}

	/** The binding of {@code declared}, a composite, or of its element, a collection of composites, for {@code java}. */
	private List<TypeBinding> bindingsOf(BlockMetadata.DeclaredType declared, java.lang.reflect.Type java,
			Connection connection) {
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
	 * A cursor needs no name; a collection or a composite needs the one in {@code resultType}; a
	 * scalar takes its SQL type from Java. Whatever does not fit fails here, before the block runs.
	 */
	private void registerResult(CallableStatement statement, int position, Method method,
			BlockMetadata metadata, SessionTypes sessionTypes) throws SQLException {
		if (metadata.cursorResult()) {
			statement.registerOutParameter(position, Types.REF_CURSOR);
			return;
		}
		if (metadata.resultType().isBlank()) {
			int sqlType = resultSqlType(method);
			if (sqlType == Jdbc.ORACLE_JSON) {
				requireJsonType(statement.getConnection(), ":result", "declare a String, and assign the JSON text to"
						+ " :result, as in :result := o.to_clob");
				statement.registerOutParameter(position, sqlType);
				return;
			}
			if (sqlType == Jdbc.ORACLE_PLSQL_BOOLEAN) {
				// some versions read a null BOOLEAN wrong: see NullBooleanOutputs
				NullBooleanOutputs.warnIfMisread(method, CallLog.javaName(method) + " returns a BOOLEAN",
						statement.getConnection());
			}
			statement.registerOutParameter(position, sqlType, "");
			return;
		}
		BlockMetadata.DeclaredType declared = sessionTypes.of(metadata.resultType());
		Class<?> returned = ReturnType.of(method);
		if (declared.isCollection()) {
			ValueDecoder.requireList(JavaTarget.ofReturn(method, types.converters()), "the block",
					"a collection");
			String refusal = RoutineValidation.nestingRefusal(declared.collection(),
					RoutineMetadata.elementTypeOf(ReturnType.genericOf(method)));
			if (refusal != null) {
				throw new PlsqlMappingException(":result: " + refusal);
			}
		} else if (Collection.class.isAssignableFrom(returned) || returned.isArray()) {
			throw new PlsqlMappingException("resultType " + metadata.resultType()
					+ " is a composite type; declare its record or JavaBean, not " + returned.getSimpleName());
		}
		statement.registerOutParameter(position, declared.isCollection() ? Types.ARRAY : Types.STRUCT,
				bindNameOf(declared, sessionTypes.connection));
	}

	/** The declared type's name, as the connection names it: see {@code TypeNameIntegration}. */
	private static String bindNameOf(BlockMetadata.DeclaredType declared, Connection connection) throws SQLException {
		return declared.isCollection()
				? TypeNameIntegration.collectionNameOf(connection, declared.collection().bindName())
				: TypeNameIntegration.compositeNameOf(connection, declared.composite());
	}

	/**
	 * As with :result: without a dictionary, a Java boolean is a PL/SQL BOOLEAN, unless
	 * {@link PlsqlBoolean} declares the literals. A composite or a collection has to say its Oracle
	 * type with {@link PlsqlType}: the block has no signature to take it from.
	 */
	private void bindParameter(CallableStatement statement, int position, String name, Object declaredValue,
			java.lang.reflect.Parameter parameter, Method method, SessionTypes sessionTypes, Connection connection,
			CallLog log) throws SQLException {
		PlsqlBoolean literals = parameter.getAnnotation(PlsqlBoolean.class);
		AppliedConverter applied = scalarInBlock(ConverterLookup.find(types.converters(),
				parameter.getAnnotation(PlsqlConvert.class), parameter.getType(),
				RoutineMetadata.elementClassOf(parameter.getParameterizedType()), "parameter " + parameter.getName()), method);
		Object value = applied == null ? declaredValue : applied.toDatabase(declaredValue);
		Class<?> javaType = applied == null ? parameter.getType() : applied.databaseType();
		String typeName = declaredTypeOf(parameter, javaType);
		if (typeName != null) {
			bindDeclared(statement, position, name, value, sessionTypes.of(typeName), parameter, literals, method,
					connection, log);
			return;
		}
		requireNoDeclaredTypeNeeded(method, name, javaType);
		if (javaType == PlsqlJson.class) {
			requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it in the"
					+ " block, as in json_object_t(:" + name + ")");
			log.sent(name, value);
			if (value == null) {
				statement.setNull(position, Jdbc.ORACLE_JSON);
			} else {
				// checked when it was made; the driver parses it into OSON, Oracle's binary form, before sending it
				statement.setObject(position, ((PlsqlJson) value).text(), Jdbc.ORACLE_JSON);
			}
		} else if (literals == null && (javaType == boolean.class || javaType == Boolean.class)) {
			log.sent(name, value);
			statement.setObject(position, value, Jdbc.ORACLE_PLSQL_BOOLEAN);
		} else {
			Object bindable;
			try {
				bindable = ScalarCodec.encode(value, ValueConversion.from(literals));
			} catch (ScalarCodec.ConversionException e) {
				// such as a date beyond Oracle's range, named as the block's other refusals are
				throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage(), e);
			}
			log.sent(name, bindable);
			if (bindable instanceof Double number && !Double.isFinite(number)) {
				// a block's parameter has no declared type, and the driver binds a double as a NUMBER, which holds
				// no NaN nor infinity: a BINARY_DOUBLE does, and a finite double keeps its NUMBER
				Jdbc.setBinaryFloatingPoint(statement, position, number, "BINARY_DOUBLE");
			} else if (bindable instanceof Float number && !Float.isFinite(number)) {
				Jdbc.setBinaryFloatingPoint(statement, position, number, "BINARY_FLOAT");
			} else {
				// a block's parameter has no declared type: the driver binds a finite number as a NUMBER
				try {
					OracleNumberLimits.requireWithinIfNumber(bindable);
				} catch (ScalarCodec.ConversionException e) {
					throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage(), e);
				}
				statement.setObject(position, ScalarCodec.forDriver(bindable));
			}
		}
	}

	/**
	 * A {@code PlsqlJson} is Oracle's {@code JSON} type in a block, which has no dictionary to say otherwise (#136): it
	 * crosses from 21c on, with driver 21 or later. Otherwise it is refused before the call, rather than failing in the
	 * driver, {@code Invalid column type}, or in the database, {@code ORA-03115}: the block never runs. Binding it as
	 * text there instead would guess what the block expects, and the library never rewrites a block.
	 */
	private static void requireJsonType(Connection connection, String what, String wayOut) {
		DriverProfile profile = DriverProfile.of(connection);
		String missing = profile.database() < 21 ? "and Oracle " + profile.database() + " has no such type: "
				: !profile.knowsJson() ? "and driver " + profile.driver() + " does not send it: use driver 21 or later, or "
				: null;
		if (missing != null) {
			throw new PlsqlMappingException(what + " is a PlsqlJson, which in a block is Oracle's JSON type, " + missing
					+ wayOut);
		}
	}

	/** On the parameter or, for a composite, on its class. A collection is not named by its element's class. */
	private static String declaredTypeOf(java.lang.reflect.Parameter parameter, Class<?> javaType) {
		PlsqlType onParameter = parameter.getAnnotation(PlsqlType.class);
		if (onParameter != null) {
			return onParameter.value();
		}
		PlsqlType onClass = JavaProperties.isComposite(javaType) ? javaType.getAnnotation(PlsqlType.class) : null;
		return onClass == null ? null : onClass.value();
	}

	/** Sent as a scalar, a List or a JavaBean would reach Oracle as something it cannot read ({@code ORA-17004}). */
	private static void requireNoDeclaredTypeNeeded(Method method, String name, Class<?> javaType) {
		if (Collection.class.isAssignableFrom(javaType) || (javaType.isArray() && javaType != byte[].class)) {
			throw new PlsqlMappingException("parameter " + name + " is a "
					+ javaType.getSimpleName() + "; in a block, declare its Oracle type with @PlsqlType, as in"
					+ " @PlsqlType(\"NAME_LIST_T\")");
		}
		if (JavaProperties.isComposite(javaType)) {
			throw new PlsqlMappingException("parameter " + name + " is "
					+ javaType.getSimpleName() + ", a composite; in a block, declare its Oracle type with @PlsqlType,"
					+ " on the parameter or on " + javaType.getSimpleName() + ", as in @PlsqlType(\"ADDRESS_T\")");
		}
	}

	/** A null still needs the type's name: without it, Oracle does not know what the block receives. */
	private void bindDeclared(CallableStatement statement, int position, String name, Object value,
			BlockMetadata.DeclaredType type, java.lang.reflect.Parameter parameter, PlsqlBoolean literals,
			Method method, Connection connection, CallLog log) throws SQLException {
		boolean many = value instanceof Collection<?> || (value != null && value.getClass().isArray());
		if (type.isCollection()) {
			String refusal = RoutineValidation.nestingRefusal(type.collection(),
					RoutineMetadata.elementTypeOf(parameter.getParameterizedType()));
			if (refusal != null) {
				throw new PlsqlMappingException("parameter " + name + ": " + refusal);
			}
		} else if (many || Collection.class.isAssignableFrom(parameter.getType())) {
			throw new PlsqlMappingException("parameter " + name + " is declared as "
					+ type.composite().bindName() + ", a composite type, but is a "
					+ (value == null ? parameter.getType() : value.getClass()).getSimpleName()
					+ "; name the collection type in @PlsqlType");
		}
		int sqlType = type.isCollection() ? Types.ARRAY : Types.STRUCT;
		if (value == null) {
			log.sent(name, null);
			statement.setNull(position, sqlType, bindNameOf(type, connection));
			return;
		}
		Object bindable = type.isCollection()
				? encoder.encodeCollection(value, type.collection(), literals, connection)
				: types.binding(value.getClass(), type.composite(), connection).toStruct(value, connection);
		log.sent(name, bindable);
		statement.setObject(position, bindable);
	}

	/**
	 * Without a dictionary, the SQL type of a scalar comes from what Java declares, and this is the
	 * only place in the library where that happens.
	 */
	private int resultSqlType(Method method) {
		AppliedConverter applied = scalarInBlock(RoutineMetadata.converterOfReturn(method, types.converters()), method);
		Class<?> returnType = applied == null ? ReturnType.of(method) : applied.databaseType();
		if (returnType == boolean.class || returnType == Boolean.class) {
			return method.isAnnotationPresent(PlsqlBoolean.class) ? Types.VARCHAR : Jdbc.ORACLE_PLSQL_BOOLEAN;
		}
		if (returnType == PlsqlJson.class) {
			return Jdbc.ORACLE_JSON;
		}
		if (returnType == java.time.LocalDate.class || returnType == java.sql.Date.class) {
			return Types.DATE;
		}
		if (returnType == java.time.LocalDateTime.class) {
			return Types.TIMESTAMP;
		}
		if (returnType == java.time.OffsetDateTime.class || returnType == java.time.ZonedDateTime.class
				|| returnType == java.time.Instant.class) {
			return Jdbc.ORACLE_TIMESTAMPTZ;
		}
		if (Number.class.isAssignableFrom(returnType) || returnType.isPrimitive()) {
			return Types.NUMERIC;
		}
		return Types.VARCHAR;
	}

	/** A block has no scalar collection to convert per element, nor a dictionary to validate against. */
	private static AppliedConverter scalarInBlock(AppliedConverter applied, Method method) {
		if (applied != null && applied.elementWise()) {
			throw new PlsqlMappingException("in a block, a converter only applies to a scalar"
					+ " value");
		}
		return applied;
	}

	/** A cursor or a collection is read as it is for a routine, and a {@code NULL} collection becomes an empty list. */
	private Object decodeResult(CallableStatement statement, Method method, BlockMetadata metadata,
			SessionTypes sessionTypes, Connection connection) throws SQLException {

		JavaTarget target = JavaTarget.ofReturn(method, types.converters());
		if (metadata.cursorResult()) {
			return decoder.decodeCursor((java.sql.ResultSet) statement.getObject(metadata.resultPosition()), target,
					"the block", connection);
		}
		if (metadata.resultType().isBlank()) {
			AppliedConverter applied = scalarInBlock(RoutineMetadata.converterOfReturn(method, types.converters()),
					method);
			Class<?> read = applied == null ? ReturnType.of(method) : applied.databaseType();
			// Oracle's JSON type by its text: getObject would need a connection property
			Object raw = read == PlsqlJson.class
					? JsonCodec.read(statement.getString(metadata.resultPosition()), PlsqlJson.class)
					: ScalarCodec.read(statement, metadata.resultPosition(), read);
			return applied == null
					? ScalarCodec.decode(raw, ReturnType.of(method), JavaTarget.returnConversion(method), connection)
					: applied.fromDatabase(ScalarCodec.decode(raw, applied.databaseType(),
							JavaTarget.returnConversion(method), connection));
		}
		Object raw = statement.getObject(metadata.resultPosition());
		BlockMetadata.DeclaredType declared = sessionTypes.of(metadata.resultType());
		if (declared.isCollection()) {
			scalarInBlock(target.converter(), method);
			if (raw == null) {
				// NULL, as a routine's return value reads it (#213)
				return null;
			}
			java.lang.reflect.Type element = ValueDecoder.elementGenericOf(target);
			return decoder.decodeElements(OracleArrays.elements((Array) raw, ValueDecoder.classOf(element)),
					declared.collection(), element, null, target.conversion(), connection);
		}
		return raw == null ? null
				: types.binding(ReturnType.of(method), declared.composite(), connection).fromStruct((Struct) raw,
						connection);
	}
}
