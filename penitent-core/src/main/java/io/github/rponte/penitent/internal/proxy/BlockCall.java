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
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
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
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.OutParameters;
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

	/** Each method's plan, for its block and the connection's driver profile, as {@link RoutineCall}'s (#550). */
	private final CallPlans<CallPlan> plans = new CallPlans<>();

	BlockCall(TypeCache types, ValueEncoder encoder, ValueDecoder decoder) {
		this.types = types;
		this.encoder = encoder;
		this.decoder = decoder;
	}

	/**
	 * A block has no signature in the dictionary, but the types it names do: what is checked before the call is the
	 * block itself, its placeholders against the method's parameters, and the types its {@code resultType} and its
	 * {@code @PlsqlType} name, against the Java types, exactly as its first call checks them (#338).
	 */
	void validate(Method method, PlsqlBlock block, Connection connection) {
		BlockMetadata metadata = metadataOf(method, block);
		requireCarried(method, metadata);
		checkTypes(method, metadata, new SessionTypes(connection), connection);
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
	private void requireCarried(Method method, BlockMetadata metadata) {
		for (java.lang.reflect.Parameter parameter : method.getParameters()) {
			if (BlockMetadata.isTransient(parameter)) {
				continue; // reaches nothing, whatever its type
			}
			boolean output = OutParameters.isDeclaredBy(parameter);
			if (output && metadata.isCursorOutput(BlockMetadata.nameOf(method, parameter))) {
				// read as a routine's OUT cursor is, its converter per element
				requireCursorList(BlockMetadata.nameOf(method, parameter), parameter);
				continue;
			}
			AppliedConverter applied = scalarInBlock(converterOf(parameter), method);
			Class<?> sent = applied == null ? carriedClassOf(parameter) : applied.databaseType();
			if (sent == Object.class && parameter.getAnnotation(PlsqlType.class) == null) {
				// bound by the value's class, whatever it was (#441)
				throw new PlsqlMappingException("parameter " + BlockMetadata.nameOf(method, parameter) + " is "
						+ OBJECT_IN_BLOCK);
			}
			if (declaredTypeOf(parameter, sent) == null) {
				// a List or a JavaBean with no Oracle type, as the call refuses it
				if (output) {
					requireNoDeclaredTypeNeededForOutput(BlockMetadata.nameOf(method, parameter), sent);
				} else {
					requireNoDeclaredTypeNeeded(method, BlockMetadata.nameOf(method, parameter), sent);
				}
			}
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
			if (!metadata.cursorResult()) {
				// a cursor of scalars takes the converter of its element, as a routine's does
				scalarInBlock(applied, method);
			}
			Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method)
					: applied.databaseType();
			if (received == Object.class && metadata.resultType().isBlank() && !metadata.cursorResult()) {
				// read as the driver gave it (#441)
				throw new PlsqlMappingException(":result is " + OBJECT_IN_BLOCK);
			}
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

	/** Why {@code Object} is refused for a block's value, after "is" (#441). */
	private static final String OBJECT_IN_BLOCK = "declared Object, which says nothing of the Oracle type it is, and a"
			+ " block has no dictionary to say it: declare the Java type of the value, as String for a VARCHAR2,"
			+ " BigDecimal for a NUMBER or LocalDateTime for a DATE";

	private AppliedConverter converterOf(java.lang.reflect.Parameter parameter) {
		return ConverterLookup.find(types.converters(), parameter.getAnnotation(PlsqlConvert.class),
				carriedClassOf(parameter), RoutineMetadata.elementClassOf(carriedTypeOf(parameter)),
				"parameter " + parameter.getName());
	}

	/** What a parameter carries: its own type, or the {@code T} of a {@code PlsqlOut<T>}. */
	private static Class<?> carriedClassOf(java.lang.reflect.Parameter parameter) {
		return OutParameters.isDeclaredBy(parameter) ? OutParameters.valueClassOf(parameter) : parameter.getType();
	}

	/** As {@link #carriedClassOf}, with its type arguments: the {@code E} of a {@code List<E>}. */
	private static java.lang.reflect.Type carriedTypeOf(java.lang.reflect.Parameter parameter) {
		return OutParameters.isDeclaredBy(parameter) ? OutParameters.valueTypeOf(parameter)
				: parameter.getParameterizedType();
	}

	/** A cursor is read into a {@code List}, of rows or of a scalar, and into nothing else. */
	private static void requireCursorList(String name, java.lang.reflect.Parameter parameter) {
		Class<?> held = carriedClassOf(parameter);
		if (!List.class.isAssignableFrom(held)) {
			throw new PlsqlMappingException("parameter " + name + " is a cursor; declare PlsqlOut<List<T>>, not PlsqlOut<"
					+ held.getSimpleName() + ">");
		}
	}

	/**
	 * As {@link #requireNoDeclaredTypeNeeded}, for an output: read without its Oracle type, a {@code List} or a JavaBean
	 * would be registered as text, and a {@code List} may be a cursor the block opens.
	 */
	private static void requireNoDeclaredTypeNeededForOutput(String name, Class<?> held) {
		if (Collection.class.isAssignableFrom(held) || (held.isArray() && held != byte[].class)) {
			throw new PlsqlMappingException("parameter " + name + " is a PlsqlOut<" + held.getSimpleName() + ">; in a"
					+ " block, declare its Oracle type with @PlsqlType, as in @PlsqlType(\"NAME_LIST_T\"), or open it as"
					+ " a cursor with OPEN :" + name + " FOR");
		}
		if (JavaProperties.isComposite(held)) {
			throw new PlsqlMappingException("parameter " + name + " is a PlsqlOut<" + held.getSimpleName() + ">, a"
					+ " composite; in a block, declare its Oracle type with @PlsqlType, on the parameter or on "
					+ held.getSimpleName() + ", as in @PlsqlType(\"ADDRESS_T\")");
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
		CallPlan plan = plans.of(method, metadata, DriverProfile.of(connection), p -> compile(method, metadata));
		for (int i = 0; i < args.length; i++) {
			if (args[i] == null) {
				requireHolder(plan, i);
			}
		}
		// one per call: it reads the session's schema once, for the check and the run alike
		SessionTypes sessionTypes = new SessionTypes(connection);
		// part of compiling, as a routine's checks are: refused before the run, which the log covers (#550)
		checkTypes(method, metadata, sessionTypes, connection);

		CallListener log = RunLog.block(method, metadata.sql());
		log.beforeRun();
		try {
			Object result = run(plan, args, sessionTypes, connection, log);
			log.afterRun();
			return result;
		} catch (RuntimeException e) {
			log.afterRunFailure(e);
			throw e;
		}
	}

	/** A {@code PlsqlOut} passed as {@code null}, at {@code index}, refused. */
	private static void requireHolder(CallPlan plan, int index) {
		for (CallPlan.Slot each : plan.slots()) {
			CallPlan.BlockSlot slot = (CallPlan.BlockSlot) each;
			if (slot.index() == index && slot.output()) {
				throw new PlsqlMappingException("parameter " + slot.name() + " is a PlsqlOut; pass one, not null, as"
						+ " new PlsqlOut<>() or PlsqlOut.of(value)");
			}
		}
	}

	/**
	 * The block's plan (#550): for each placeholder, its slot, in the placeholders' order, and for {@code :result} its
	 * own, with what a run would otherwise resolve on every call from the method by reflection. What the block refuses
	 * of its Java types alone is refused here, and the plan is not kept.
	 */
	private CallPlan compile(Method method, BlockMetadata metadata) {
		requireCarried(method, metadata);
		java.lang.reflect.Parameter[] parameters = method.getParameters();
		Map<String, Integer> indexes = new java.util.HashMap<>();
		for (int i = 0; i < parameters.length; i++) {
			if (!BlockMetadata.isTransient(parameters[i])) {
				indexes.put(BlockMetadata.nameOf(method, parameters[i]), i);
			}
		}
		List<String> placeholders = metadata.placeholders();
		List<CallPlan.Slot> slots = new java.util.ArrayList<>(placeholders.size());
		for (int i = 0; i < placeholders.size(); i++) {
			if (i + 1 != metadata.resultPosition()) {
				int index = indexes.get(placeholders.get(i));
				slots.add(slotOf(method, metadata, index, parameters[index], placeholders.get(i), i + 1));
			}
		}
		return new CallPlan(method, new CallPlan.Block(metadata), slots,
				ReturnType.of(method) == void.class ? null : resultSlotOf(method, metadata));
	}

	/** The slot of {@code parameter}, the {@code index}-th, at its placeholder's {@code position}. */
	private CallPlan.BlockSlot slotOf(Method method, BlockMetadata metadata, int index,
			java.lang.reflect.Parameter parameter, String name, int position) {
		boolean output = OutParameters.isDeclaredBy(parameter);
		boolean cursor = output && metadata.isCursorOutput(name);
		// a cursor's converter is its element's, as a routine's
		AppliedConverter applied = cursor ? converterOf(parameter) : scalarInBlock(converterOf(parameter), method);
		Class<?> sent = applied == null || applied.elementWise() ? carriedClassOf(parameter) : applied.databaseType();
		PlsqlBoolean literals = parameter.getAnnotation(PlsqlBoolean.class);
		String declared = cursor ? null : declaredTypeOf(parameter, sent);
		return new CallPlan.BlockSlot(index, parameter, name, position, output, cursor, literals, applied, sent,
				carriedClassOf(parameter), carriedTypeOf(parameter), declared,
				output ? JavaTarget.ofBlockOutput(parameter, name, applied) : null,
				output && !cursor && declared == null ? scalarSqlType(sent, literals != null) : 0);
	}

	/** The slot of {@code :result}: a cursor, the type {@code resultType} names, or a scalar by its Java type. */
	private CallPlan.BlockSlot resultSlotOf(Method method, BlockMetadata metadata) {
		boolean cursor = metadata.cursorResult();
		AppliedConverter applied = RoutineMetadata.converterOfReturn(method, types.converters());
		Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method) : applied.databaseType();
		String declared = cursor || metadata.resultType().isBlank() ? null : metadata.resultType();
		return new CallPlan.BlockSlot(CallPlan.Slot.RESULT, null, "result", metadata.resultPosition(), true, cursor,
				method.getAnnotation(PlsqlBoolean.class), applied, received, ReturnType.of(method),
				ReturnType.genericOf(method), declared, JavaTarget.ofReturn(method, types.converters()),
				!cursor && declared == null ? resultSqlType(method) : 0);
	}

	private Object run(CallPlan plan, Object[] args, SessionTypes sessionTypes, Connection connection,
			CallListener log) {
		Method method = plan.method();
		String sql = plan.source().sql();
		CallPlan.BlockSlot returned = (CallPlan.BlockSlot) plan.result();
		try (CallableStatement statement = connection.prepareCall(sql)) {

			if (returned != null) {
				try {
					registerResult(statement, returned, method, sessionTypes);
				} catch (DriverFailure e) {
					throw bindingFailure(e, returned, method, sql);
				}
			}
			for (CallPlan.Slot each : plan.slots()) {
				CallPlan.BlockSlot slot = (CallPlan.BlockSlot) each;
				try {
					if (slot.output()) {
						bindOutput(statement, slot, (PlsqlOut<?>) args[slot.index()], method, sessionTypes, connection,
								log);
					} else {
						bindParameter(statement, slot, args[slot.index()], sessionTypes, connection, log);
					}
				} catch (DriverFailure e) {
					throw bindingFailure(e, slot, method, sql);
				}
			}

			log.beforeRoundTrip();
			Jdbc.execute(statement, sql, blockOf(method));
			log.afterRoundTrip();
			try {
				// all read before any is set: a failure reading one leaves every PlsqlOut as it was
				Object[] outs = readOutputs(statement, plan, args.length, sessionTypes, connection, log);
				Object result = returned == null ? null
						: decodeOutput(statement, returned.position(), returned.out(), returned.cursor(),
								returned.declaredType(), method, sessionTypes, connection);
				if (outs != null) {
					for (CallPlan.Slot each : plan.slots()) {
						CallPlan.BlockSlot slot = (CallPlan.BlockSlot) each;
						if (slot.output()) {
							PlsqlOutAccess.set((PlsqlOut<?>) args[slot.index()], outs[slot.index()]);
						}
					}
				}
				if (returned != null) {
					log.resultRead(result);
				}
				return result;
			} catch (ScalarCodec.ConversionException e) {
				throw new PlsqlMappingException(e.getMessage(), e);
			} catch (SQLException e) {
				throw new SqlFailure(sql, e, PlsqlFailure.Phase.RESULT);
			} catch (DriverFailure e) {
				throw e.ofCall(blockOf(method), sql, PlsqlFailure.Phase.RESULT);
			}
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.PREPARATION);
		} catch (DriverFailure e) {
			// preparing or closing the statement
			throw e.ofCall(blockOf(method), sql, e.operation().endsWith(".close") ? PlsqlFailure.Phase.RESULT
					: PlsqlFailure.Phase.PREPARATION);
		}
	}

	/** Binding: the method, which the message starts with, names the block; otherwise the block. */
	private static RuntimeException bindingFailure(DriverFailure e, CallPlan.BlockSlot slot, Method method,
			String sql) {
		return e.inBinding() ? e.ofBinding(":" + slot.name())
				: e.ofCall(":" + slot.name() + " of " + blockOf(method), sql, PlsqlFailure.Phase.PREPARATION);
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
				schema = types.dictionary(connection).currentSchema();
			}
			return types.declaredType(schema, declared, connection);
		}
	}

	/**
	 * Checks the types the block names, its {@code resultType} and its parameters' {@code @PlsqlType}, against the Java
	 * types, and, all the way down, the composites it reads and sends, whatever the values (#178): by {@code validate}
	 * and on the first call alike, so that both refuse the same, with the same message (#338). Once per method, until
	 * the proxy's types are read again. What depends on a value, as a composite sent as a subclass, stays for the call.
	 */
	private void checkTypes(Method method, BlockMetadata metadata, SessionTypes sessionTypes, Connection connection) {
		if (types.checked(method)) {
			return;
		}
		java.lang.reflect.Parameter[] parameters = method.getParameters();
		if (metadata.resultPosition() >= 0 && !metadata.cursorResult()) {
			if (!metadata.resultType().isBlank()) {
				BlockMetadata.DeclaredType declared = sessionTypes.of(metadata.resultType());
				requireResultToFit(method, metadata, declared);
				requireIndexByReadable(":result", declared, ReturnType.genericOf(method));
				bindingsOf(declared, ReturnType.genericOf(method), connection);
			} else if (resultSqlType(method) == Jdbc.ORACLE_JSON) {
				requireJsonType(connection, ":result", "declare a String, and assign the JSON text to :result, as in"
						+ " :result := o.to_clob");
			}
		}
		for (java.lang.reflect.Parameter parameter : parameters) {
			if (BlockMetadata.isTransient(parameter)) {
				continue;
			}
			String name = BlockMetadata.nameOf(method, parameter);
			boolean output = OutParameters.isDeclaredBy(parameter);
			if (output && metadata.isCursorOutput(name)) {
				continue; // a cursor names no type, and its rows are read as they come
			}
			AppliedConverter applied = converterOf(parameter);
			Class<?> sent = applied == null ? carriedClassOf(parameter) : applied.databaseType();
			String declared = declaredTypeOf(parameter, sent);
			if (declared != null && output) {
				// what an output sends, when it holds a value, is checked as it is sent: see bindOutput
				BlockMetadata.DeclaredType type = sessionTypes.of(declared);
				requireParameterToFit(name, type, carriedClassOf(parameter), carriedTypeOf(parameter));
				requireIndexByReadable("parameter " + name, type, carriedTypeOf(parameter));
				bindingsOf(type, carriedTypeOf(parameter), connection);
			} else if (declared != null && BlockMetadata.CURSOR_TYPE.equalsIgnoreCase(declared.strip())) {
				// a cursor the block would receive: read, never sent (#358)
				throw new PlsqlMappingException("parameter " + name + " is a cursor, which Penitent reads but never"
						+ " sends: open it in the block, as in declare c sys_refcursor; begin open c for select ...; end;,"
						+ " or send the rows as a TABLE OF collection and open the cursor over table(:rows)");
			} else if (declared != null) {
				BlockMetadata.DeclaredType type = sessionTypes.of(declared);
				requireParameterToFit(name, type, parameter.getType(), parameter.getParameterizedType());
				requireKeysCarried("parameter " + name, type);
				requireNotIndexBy(name, type);
				DriverProfile driver = DriverProfile.of(connection);
				// a collection of BOOLEAN, which drivers before 23 send wrong (#224)
				String refusal = type.collection() != null && type.collection().holdsBooleans()
						? driver.booleanElementsRefusal(type.collection().innermost().bindName())
						: null;
				if (refusal != null) {
					throw new PlsqlMappingException("parameter " + name + ": " + refusal);
				}
				bindingsOf(type, parameter.getParameterizedType(), connection)
						.forEach(binding -> binding.requireSendable(driver, connection));
			} else if (sent == PlsqlJson.class) {
				requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it"
						+ " in the block, as in json_object_t(:" + name + ")");
			}
		}
		types.markChecked(method);
	}

	/** A collection is read into a {@code List}, of what it holds; a composite into its record or JavaBean. */
	private void requireResultToFit(Method method, BlockMetadata metadata, BlockMetadata.DeclaredType declared) {
		Class<?> returned = ReturnType.of(method);
		if (declared.isCollection()) {
			ValueDecoder.requireList(JavaTarget.ofReturn(method, types.converters()), "the block", "a collection");
			String refusal = elementRefusal(declared.collection(),
					RoutineMetadata.elementTypeOf(ReturnType.genericOf(method)));
			if (refusal != null) {
				throw new PlsqlMappingException(":result: " + refusal);
			}
		} else if (!JavaProperties.isComposite(returned)) {
			throw new PlsqlMappingException("resultType " + metadata.resultType()
					+ " is a composite type; declare its record or JavaBean, not " + returned.getSimpleName());
		}
	}

	/** As {@link #requireResultToFit}: a collection is sent from a {@code List} or an array, a composite from a class. */
	private static void requireParameterToFit(String name, BlockMetadata.DeclaredType type, Class<?> javaType,
			java.lang.reflect.Type generic) {
		boolean many = Collection.class.isAssignableFrom(javaType) || (javaType.isArray() && javaType != byte[].class);
		if (type.isCollection()) {
			if (!many) {
				throw new PlsqlMappingException("parameter " + name + " is declared as "
						+ type.collection().bindName().replace("\"", "") + ", a collection, but is "
						+ articled(javaType) + "; declare a List, or name the composite type in @PlsqlType");
			}
			String refusal = elementRefusal(type.collection(), RoutineMetadata.elementTypeOf(generic));
			if (refusal != null) {
				throw new PlsqlMappingException("parameter " + name + ": " + refusal);
			}
		} else if (many) {
			throw new PlsqlMappingException("parameter " + name + " is declared as " + type.composite().bindName()
					+ ", a composite type, but is a " + javaType.getSimpleName()
					+ "; name the collection type in @PlsqlType");
		} else if (!JavaProperties.isComposite(javaType)) {
			throw new PlsqlMappingException("parameter " + name + " is declared as " + type.composite().bindName()
					+ ", a composite type, but is " + articled(javaType) + "; declare its record or JavaBean");
		}
	}

	/**
	 * Why the Java element does not fit the collection, or {@code null}: its levels, as for a routine, and then what the
	 * innermost one holds, composites into a record or a JavaBean, and scalars into anything but one. A routine's
	 * dictionary says the second; a block's had nothing to, and a value that did not fit failed in the driver, or did not
	 * fail while the collection was {@code NULL}.
	 */
	private static String elementRefusal(CollectionType collection, java.lang.reflect.Type javaElement) {
		String nesting = RoutineValidation.nestingRefusal(collection, javaElement);
		if (nesting != null) {
			return nesting;
		}
		CollectionType level = collection;
		java.lang.reflect.Type element = javaElement;
		while (level.collectionElement() != null && element != null) {
			level = level.collectionElement();
			element = RoutineMetadata.elementTypeOf(element);
		}
		Class<?> elementClass = element instanceof Class<?> c ? c
				: element instanceof java.lang.reflect.ParameterizedType p ? (Class<?>) p.getRawType() : null;
		if (elementClass == null) {
			return null;
		}
		String holder = level.bindName().replace("\"", "");
		if (level.compositeElement() == null && elementClass == Object.class && level.scalar() != null) {
			// an element declared Object, read as the driver gave it (#441)
			return holder + " is a collection of " + level.scalar().shown() + ", " + RoutineValidation.elementNotObject(
					level.scalar(), "List<Object>");
		}
		if (level.compositeElement() != null && !JavaProperties.isComposite(elementClass)) {
			return holder + " holds " + level.compositeElement().bindName().replace("\"", "")
					+ ", so its Java element must be its record or JavaBean, not " + element.getTypeName();
		}
		if (level.compositeElement() == null && JavaProperties.isComposite(elementClass)) {
			return holder + " holds " + (level.scalarElement() == null ? "scalars" : level.scalarElement())
					+ ", not composites, so its Java element cannot be "
					+ element.getTypeName();
		}
		return null;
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
	private void registerResult(CallableStatement statement, CallPlan.BlockSlot result, Method method,
			SessionTypes sessionTypes) throws SQLException {
		int position = result.position();
		if (result.cursor()) {
			statement.registerOutParameter(position, Types.REF_CURSOR);
			return;
		}
		if (result.declaredType() == null) {
			int sqlType = result.sqlType();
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
		// what it is read into was checked before the call, with the types the block names: see checkTypes
		BlockMetadata.DeclaredType declared = sessionTypes.of(result.declaredType());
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
	private void bindParameter(CallableStatement statement, CallPlan.BlockSlot slot, Object declaredValue,
			SessionTypes sessionTypes, Connection connection, CallListener log) throws SQLException {
		int position = slot.position();
		String name = slot.name();
		PlsqlBoolean literals = slot.literals();
		AppliedConverter applied = slot.converter();
		Object value = applied == null ? declaredValue : applied.toDatabase(declaredValue);
		// what it is sent as, and the type it declares, were checked as the plan was compiled: see requireCarried
		Class<?> javaType = slot.sent();
		String typeName = slot.declaredType();
		if (typeName != null) {
			bindDeclared(statement, position, name, value, sessionTypes.of(typeName), slot.carried(),
					slot.carriedGeneric(), literals, connection, log);
			return;
		}
		if (javaType == PlsqlJson.class) {
			requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it in the"
					+ " block, as in json_object_t(:" + name + ")");
			log.bound(name, value);
			if (value == null) {
				statement.setNull(position, Jdbc.ORACLE_JSON);
			} else {
				// checked when it was made; the driver parses it into OSON, Oracle's binary form, before sending it
				statement.setObject(position, ((PlsqlJson) value).text(), Jdbc.ORACLE_JSON);
			}
		} else if (literals == null && (javaType == boolean.class || javaType == Boolean.class)) {
			log.bound(name, value);
			statement.setObject(position, value, Jdbc.ORACLE_PLSQL_BOOLEAN);
		} else {
			Object bindable;
			try {
				bindable = ScalarCodec.encode(value, ValueConversion.from(literals));
			} catch (ScalarCodec.ConversionException e) {
				// such as a date beyond Oracle's range, named as the block's other refusals are
				throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage(), e);
			}
			log.bound(name, bindable);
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
				// a text goes in the database's character set, which may not hold all of it (#460)
				DatabaseCharset.requireHeld(bindable, null, "parameter " + name, connection);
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
			BlockMetadata.DeclaredType type, Class<?> javaType, java.lang.reflect.Type generic, PlsqlBoolean literals,
			Connection connection, CallListener log) throws SQLException {
		boolean many = value instanceof Collection<?> || (value != null && value.getClass().isArray());
		if (type.isCollection()) {
			String refusal = RoutineValidation.nestingRefusal(type.collection(), RoutineMetadata.elementTypeOf(generic));
			if (refusal != null) {
				throw new PlsqlMappingException("parameter " + name + ": " + refusal);
			}
		} else if (many || Collection.class.isAssignableFrom(javaType)) {
			throw new PlsqlMappingException("parameter " + name + " is declared as "
					+ type.composite().bindName() + ", a composite type, but is a "
					+ (value == null ? javaType : value.getClass()).getSimpleName()
					+ "; name the collection type in @PlsqlType");
		}
		int sqlType = type.isCollection() ? Types.ARRAY : Types.STRUCT;
		if (value == null) {
			if (!type.isCollection()) {
				// a RECORD with a NOT NULL field, which the block would get as NULL fields (#436)
				types.requireNullable(type.composite(), "parameter " + name, connection);
			}
			log.bound(name, null);
			statement.setNull(position, sqlType, bindNameOf(type, connection));
			return;
		}
		Object bindable = type.isCollection()
				? encoder.encodeCollection(value, type.collection(), literals, connection)
				: types.binding(value.getClass(), type.composite(), connection).toStruct(value, connection);
		log.bound(name, bindable);
		statement.setObject(position, bindable);
	}

	/**
	 * Without a dictionary, the SQL type of a scalar comes from what Java declares, and this is the
	 * only place in the library where that happens.
	 */
	private int resultSqlType(Method method) {
		AppliedConverter applied = scalarInBlock(RoutineMetadata.converterOfReturn(method, types.converters()), method);
		return scalarSqlType(applied == null ? ReturnType.of(method) : applied.databaseType(),
				method.isAnnotationPresent(PlsqlBoolean.class));
	}

	/** The SQL type a scalar output is registered with, from its Java type: {@code :result} and a {@code PlsqlOut}. */
	private static int scalarSqlType(Class<?> returnType, boolean literals) {
		if (returnType == boolean.class || returnType == Boolean.class) {
			return literals ? Types.VARCHAR : Jdbc.ORACLE_PLSQL_BOOLEAN;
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

	/**
	 * An output read back, {@code :result} or a {@code PlsqlOut}: a cursor or a collection as for a routine, a
	 * composite by the type the block names, and a scalar by its Java type.
	 */
	private Object decodeOutput(CallableStatement statement, int position, JavaTarget target, boolean cursor,
			String typeName, Method method, SessionTypes sessionTypes, Connection connection) throws SQLException {
		if (cursor) {
			return decoder.decodeCursor((java.sql.ResultSet) statement.getObject(position), target, "the block",
					connection);
		}
		if (typeName == null || typeName.isBlank()) {
			AppliedConverter applied = scalarInBlock(target.converter(), method);
			Class<?> read = applied == null ? target.type() : applied.databaseType();
			// Oracle's JSON type by its text: getObject would need a connection property
			Object raw = read == PlsqlJson.class
					? JsonCodec.read(statement.getString(position), PlsqlJson.class)
					: ScalarCodec.read(statement, position, read);
			return applied == null
					? ScalarCodec.decode(raw, target.type(), target.conversion(), connection)
					: applied.fromDatabase(ScalarCodec.decode(raw, applied.databaseType(), target.conversion(),
							connection));
		}
		Object raw = statement.getObject(position);
		BlockMetadata.DeclaredType declared = sessionTypes.of(typeName);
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
				: types.binding(target.type(), declared.composite(), connection).fromStruct((Struct) raw, connection);
	}

	/**
	 * A {@code PlsqlOut} at the single position of its placeholder (#356): registered as an output and, when it holds
	 * a value, set there as well, which makes it an {@code IN OUT}. An empty one reaches the block as {@code NULL}. A
	 * cursor is only read, and an {@code INDEX BY} only read too: the driver would write it from index 0.
	 */
	private void bindOutput(CallableStatement statement, CallPlan.BlockSlot slot, PlsqlOut<?> holder, Method method,
			SessionTypes sessionTypes, Connection connection, CallListener log) throws SQLException {
		int position = slot.position();
		String name = slot.name();
		Object value = holder.get();
		if (slot.cursor()) {
			if (value != null) {
				throw new PlsqlMappingException("parameter " + name + " is a cursor, which is read and never sent; pass"
						+ " an empty PlsqlOut, as new PlsqlOut<>()");
			}
			statement.registerOutParameter(position, Types.REF_CURSOR);
			return;
		}
		PlsqlBoolean literals = slot.literals();
		AppliedConverter applied = slot.converter();
		String typeName = slot.declaredType();
		if (typeName != null) {
			BlockMetadata.DeclaredType type = sessionTypes.of(typeName);
			if (value != null) {
				requireSendable(name, type, slot.carriedGeneric(), connection);
				bindDeclared(statement, position, name, applied == null ? value : applied.toDatabase(value), type,
						slot.carried(), slot.carriedGeneric(), literals, connection, log);
			}
			statement.registerOutParameter(position, type.isCollection() ? Types.ARRAY : Types.STRUCT,
					bindNameOf(type, connection));
			return;
		}
		if (value != null) {
			bindParameter(statement, slot, value, sessionTypes, connection, log);
		}
		int sqlType = slot.sqlType();
		if (sqlType == Jdbc.ORACLE_JSON) {
			requireJsonType(connection, "parameter " + name, "declare a String, and assign the JSON text to :" + name);
		} else if (sqlType == Jdbc.ORACLE_PLSQL_BOOLEAN) {
			// some versions read a null BOOLEAN wrong: see NullBooleanOutputs
			NullBooleanOutputs.warnIfMisread(method, CallLog.javaName(method) + " reads a BOOLEAN into parameter " + name,
					connection);
		}
		statement.registerOutParameter(position, sqlType, "");
	}

	/**
	 * An {@code INDEX BY} read as a routine's is (#359): an {@code INDEX BY VARCHAR2} not at all, since JDBC carries
	 * its values but not its keys, and no {@code ZonedDateTime} element, which the driver reads as {@code null}. Before,
	 * a block read both without a word.
	 */
	private static void requireIndexByReadable(String what, BlockMetadata.DeclaredType type,
			java.lang.reflect.Type generic) {
		if (!type.isIndexBy()) {
			return;
		}
		requireKeysCarried(what, type);
		String refusal = RoutineValidation.indexByRefusal(RoutineMetadata.elementClassOf(generic));
		if (refusal != null) {
			throw new PlsqlMappingException(what + ": " + refusal);
		}
	}

	/** An {@code INDEX BY VARCHAR2} is its keys: a list of its values would drop them, reading or sending. */
	private static void requireKeysCarried(String what, BlockMetadata.DeclaredType type) {
		if (type.isIndexBy() && type.indexBy().contains("CHAR")) {
			throw new PlsqlMappingException(what + ": " + type.collection().bindName().replace("\"", "")
					+ " is INDEX BY " + type.indexBy() + ", and JDBC does not carry the keys: copy its keys and values"
					+ " into TABLE OF collections in the block, or open a cursor over them");
		}
	}

	/**
	 * A block sends no {@code INDEX BY}, as a routine sends none (#359): the driver writes it starting at index 0, not 1,
	 * so its values arrived shifted, without a word. Whatever the value, {@code null} included: the type is what cannot
	 * be sent. Reading one is another matter, and works.
	 */
	private static void requireNotIndexBy(String name, BlockMetadata.DeclaredType type) {
		if (type.isIndexBy()) {
			throw new PlsqlMappingException("parameter " + name + ": " + type.collection().bindName().replace("\"", "")
					+ " is INDEX BY, and the driver would write it starting at index 0, not 1: send a TABLE OF"
					+ " collection, and copy it into the INDEX BY in the block, as in for i in 1 .. src.count loop"
					+ " l(i) := src(i); end loop");
		}
	}

	/** What an {@code IN OUT} sends is checked as an {@code IN} parameter's is, before the call. */
	private void requireSendable(String name, BlockMetadata.DeclaredType type, java.lang.reflect.Type generic,
			Connection connection) {
		if (type.isIndexBy()) {
			throw new PlsqlMappingException("parameter " + name + ": " + type.collection().bindName().replace("\"", "")
					+ " is INDEX BY, and the driver would write it starting at index 0, not 1; pass an empty PlsqlOut,"
					+ " which only reads it, or declare a TABLE OF collection");
		}
		DriverProfile driver = DriverProfile.of(connection);
		String refusal = type.collection() != null && type.collection().holdsBooleans()
				? driver.booleanElementsRefusal(type.collection().innermost().bindName())
				: null;
		if (refusal != null) {
			throw new PlsqlMappingException("parameter " + name + ": " + refusal);
		}
		bindingsOf(type, generic, connection).forEach(binding -> binding.requireSendable(driver, connection));
	}

	/** Every {@code PlsqlOut} of the block, read back, but not yet set: at its argument's index, or {@code null}. */
	private Object[] readOutputs(CallableStatement statement, CallPlan plan, int arguments, SessionTypes sessionTypes,
			Connection connection, CallListener log) throws SQLException {
		Object[] outs = null;
		for (CallPlan.Slot each : plan.slots()) {
			CallPlan.BlockSlot slot = (CallPlan.BlockSlot) each;
			if (!slot.output()) {
				continue;
			}
			if (outs == null) {
				outs = new Object[arguments];
			}
			Object value = decodeOutput(statement, slot.position(), slot.out(), slot.cursor(), slot.declaredType(),
					plan.method(), sessionTypes, connection);
			log.outRead(slot.name(), value);
			outs[slot.index()] = value;
		}
		log.afterOuts();
		return outs;
	}
}
