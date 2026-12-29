package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.rponte.penitent.internal.binding.ArrayBinder;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.Direction;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.ScalarSpelling;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.binding.JavaProperties;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.convert.CollectionType;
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
	private final PlanRun run;

	/** Per instance, for the same reason as {@link TypeCache}. */
	private final Map<Method, BlockMetadata> blocks = new ConcurrentHashMap<>();

	/** Each method's plan, for its block and the connection's driver profile, as {@link RoutineCall}'s (#550). */
	private final CallPlans<CallPlan> plans = new CallPlans<>();

	BlockCall(TypeCache types, ValueEncoder encoder, ValueDecoder decoder) {
		this.types = types;
		this.run = new PlanRun(types, encoder, decoder);
	}

	/**
	 * A block has no signature in the dictionary, but the types it names do: what is checked before the call is the
	 * block itself, its placeholders against the method's parameters, and the types its {@code resultType} and its
	 * {@code @PlsqlType} name, against the Java types, exactly as its first call checks them (#338).
	 */
	void validate(Method method, PlsqlBlock block, Connection connection) {
		BlockMetadata metadata = metadataOf(method, block);
		requireCarried(method, metadata);
		checkTypes(method, metadata, new SessionTypes(types, connection), connection);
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
		if (namesScalar(onClass.value())) {
			throw classNamesScalar(Where.Parameter.ofBlock("result", blockName(method)), received, onClass.value());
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
			// a literal with blanks it cannot have, as a routine's (#554)
			String blanks = BooleanStrategy.blanksRefusal(parameter.getAnnotation(PlsqlBoolean.class));
			if (blanks != null) {
				throw new PlsqlMappingException("parameter " + BlockMetadata.nameOf(method, parameter) + ": " + blanks);
			}
			boolean output = OutParameters.isDeclaredBy(parameter);
			if (output && metadata.isCursorOutput(BlockMetadata.nameOf(method, parameter))) {
				// read as a routine's OUT cursor is, its converter per element
				requireCursorList(BlockMetadata.nameOf(method, parameter), parameter);
				continue;
			}
			AppliedConverter applied = scalarInBlock(converterOf(parameter), method);
			Class<?> sent = applied == null ? carriedClassOf(parameter) : applied.databaseType();
			if (sent == Object.class && declaredTypeOf(parameter, sent) == null) {
				// bound by the value's class, whatever it was (#441)
				throw new PlsqlMappingException("parameter " + BlockMetadata.nameOf(method, parameter) + " is "
						+ OBJECT_IN_BLOCK);
			}
			PlsqlType onParameter = parameter.getAnnotation(PlsqlType.class);
			boolean many = Collection.class.isAssignableFrom(sent) || (sent.isArray() && sent != byte[].class);
			if (onParameter != null && namesScalar(onParameter.value()) && (many || JavaProperties.isComposite(sent))) {
				// a scalar's type, declared for a composite or a collection, which it is not (#602)
				throw new PlsqlMappingException(Where.Parameter.ofBlock(BlockMetadata.nameOf(method, parameter),
						blockName(method)).shown() + " is declared as " + onParameter.value() + ", a scalar type, but is "
						+ articled(sent) + ": name its composite or collection type in @PlsqlType, or send a scalar");
			}
			PlsqlType onClass = JavaProperties.isComposite(sent) ? sent.getAnnotation(PlsqlType.class) : null;
			if (onParameter == null && onClass != null && namesScalar(onClass.value())) {
				throw classNamesScalar(Where.Parameter.ofBlock(BlockMetadata.nameOf(method, parameter),
						blockName(method)), sent, onClass.value());
			}
			if (declaredTypeOf(parameter, sent) == null) {
				// a List or a JavaBean with no Oracle type, as the call refuses it
				if (output) {
					requireNoDeclaredTypeNeededForOutput(BlockMetadata.nameOf(method, parameter), sent);
				} else {
					requireNoDeclaredTypeNeeded(method, BlockMetadata.nameOf(method, parameter), sent);
				}
			}
			if (declaredTypeOf(parameter, sent) == null && Map.class.isAssignableFrom(sent)) {
				String name = BlockMetadata.nameOf(method, parameter);
				throw new PlsqlMappingException("parameter " + name + " is " + articled(sent) + ", which says nothing of"
						+ " the Oracle type it is, and a block has no dictionary to say it: declare a String, with the JSON"
						+ " text, and convert it in the block, as in json_object_t(:" + name + "), or declare a converter,"
						+ " with @PlsqlConvert");
			}
			if (declaredTypeOf(parameter, sent) == null && isUncarriedJdkType(sent)) {
				throw new PlsqlMappingException("parameter " + BlockMetadata.nameOf(method, parameter) + " is "
						+ articled(sent) + ", which is not a type Penitent carries: declare a converter, with"
						+ " @PlsqlConvert, to one it carries, as PlsqlConverter<" + sent.getSimpleName()
						+ ", LocalDateTime>");
			}
		}
		if (ReturnType.of(method) != void.class) {
			String blanks = BooleanStrategy.blanksRefusal(method.getAnnotation(PlsqlBoolean.class));
			if (blanks != null) {
				throw new PlsqlMappingException(":result: " + blanks);
			}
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
		RoutineMetadata.requireNotOfNested(types.converters(), parameter.getAnnotation(PlsqlConvert.class),
				carriedTypeOf(parameter), "parameter " + parameter.getName());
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
		Session session = Session.of(connection);
		CallPlan plan = plans.of(method, metadata, session.driver(), p -> compile(method, metadata));
		for (int i = 0; i < args.length; i++) {
			if (args[i] == null) {
				requireHolder(plan, i);
			}
		}
		// one per call: it reads the session's schema once, for the check and the run alike
		SessionTypes sessionTypes = new SessionTypes(types, connection);
		// part of compiling, as a routine's checks are: refused before the run, which the log covers (#550)
		checkTypes(method, metadata, sessionTypes, connection);

		return run.run(plan, args, sessionTypes, connection, session);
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
		return new CallPlan(method, new CallPlan.Block(metadata, blockOf(method)), slots,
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
		Where.Parameter where = Where.Parameter.ofBlock(name, blockName(method));
		OracleScalar scalar = cursor ? null : scalarTypeOf(parameter, where);
		String declared = cursor ? null : declaredTypeOf(parameter, sent);
		if (scalar == null && declared == null && !cursor) {
			// a JDBC LOB declares its LOB, as @PlsqlType would (#135)
			scalar = CallPlan.lobOf(sent);
		}
		return new CallPlan.BlockSlot(index, parameter, name, position, output, cursor, literals, applied, sent,
				carriedClassOf(parameter), carriedTypeOf(parameter), declared,
				output ? JavaTarget.ofBlockOutput(parameter, name, applied) : null,
				cursor || declared != null ? null
						: scalar != null ? OracleType.of(scalar)
								: CallPlan.blockTypeOf(sent, BooleanStrategy.declaresLiterals(literals)),
				cursor || declared != null ? null : CallPlan.blockFlagOf(literals), new ArrayBinder.Held(), scalar,
				scalar == null ? null : where);
	}

	/** The slot of {@code :result}: a cursor, the type {@code resultType} names, or a scalar by its Java type. */
	private CallPlan.BlockSlot resultSlotOf(Method method, BlockMetadata metadata) {
		boolean cursor = metadata.cursorResult();
		AppliedConverter applied = RoutineMetadata.converterOfReturn(method, types.converters());
		Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method) : applied.databaseType();
		Where.Parameter where = Where.Parameter.ofBlock("result", blockName(method));
		OracleScalar scalar = cursor ? null : resultScalarOf(metadata, where);
		String declared = cursor || scalar != null || metadata.resultType().isBlank() ? null : metadata.resultType();
		return new CallPlan.BlockSlot(CallPlan.Slot.RESULT, null, "result", metadata.resultPosition(), true, cursor,
				method.getAnnotation(PlsqlBoolean.class), applied, received, ReturnType.of(method),
				ReturnType.genericOf(method), declared, JavaTarget.ofReturn(method, types.converters()),
				cursor || declared != null ? null : scalar != null ? OracleType.of(scalar) : resultTypeOf(method),
				cursor || declared != null ? null : CallPlan.blockFlagOf(method.getAnnotation(PlsqlBoolean.class)),
				new ArrayBinder.Held(), scalar, scalar == null ? null : where);
	}

	/**
	 * The scalar type {@code parameter} declares with {@code @PlsqlType}, as {@code VARCHAR2(10)} (#602), or
	 * {@code null}: a composite's or a collection's name, or none. A spelling PL/SQL does not take is refused, naming
	 * {@code where}.
	 */
	private static OracleScalar scalarTypeOf(java.lang.reflect.Parameter parameter, Where where) {
		PlsqlType declared = parameter.getAnnotation(PlsqlType.class);
		return declared == null ? null : scalarOf(declared.value(), where);
	}

	/** As {@link #scalarTypeOf}, for {@code :result}'s {@code resultType}. */
	private static OracleScalar resultScalarOf(BlockMetadata metadata, Where where) {
		return metadata.resultType().isBlank() ? null : scalarOf(metadata.resultType(), where);
	}

	private static OracleScalar scalarOf(String spelling, Where where) {
		try {
			return ScalarSpelling.of(spelling);
		} catch (IllegalArgumentException e) {
			throw new PlsqlMappingException(where.shown() + ": " + e.getMessage(), e);
		}
	}

	/** A class whose {@code @PlsqlType} names a scalar's type, which a class, a composite, cannot be (#602). */
	private static PlsqlMappingException classNamesScalar(Where where, Class<?> javaType, String declared) {
		return new PlsqlMappingException(where.shown() + " is " + articled(javaType) + ", whose class declares"
				+ " @PlsqlType(\"" + declared + "\"), a scalar type: a class's @PlsqlType names the composite it is, its"
				+ " OBJECT, RECORD or %ROWTYPE");
	}

	/** Whether {@code spelling} names a scalar type, well spelled or not: then it is not a composite's. */
	private static boolean namesScalar(String spelling) {
		try {
			return ScalarSpelling.of(spelling) != null;
		} catch (IllegalArgumentException e) {
			return true;
		}
	}

	/**
	 * Fails if {@code declared}, which names no scalar type, cannot name a composite or a collection either (#602): a
	 * name in parentheses, which only a scalar's spelling has, as {@code VARCHAR3(10)}; or, held by a scalar of Java,
	 * a name the dictionary has no type of, as a misspelled scalar's {@code VARCHAR3}. A type the dictionary has, held
	 * by a scalar, is left to the composite's own refusal, which says to declare its record.
	 */
	private void requireNameOfAType(Where where, String declared, Class<?> javaType, Connection connection) {
		String name = declared.strip();
		if (name.indexOf('(') >= 0 && name.indexOf('"') < 0) {
			throw new PlsqlMappingException(where.shown() + ": " + name + " is no Oracle type: a scalar's is spelled as"
					+ " PL/SQL spells it, as VARCHAR2(10) or NUMBER(10,2), and a composite's or a collection's is a name,"
					+ " without parentheses");
		}
		boolean scalar = !JavaProperties.isComposite(javaType) && !Collection.class.isAssignableFrom(javaType)
				&& !(javaType.isArray() && javaType != byte[].class) && !Map.class.isAssignableFrom(javaType);
		if (!scalar || name.toUpperCase(java.util.Locale.ROOT).endsWith("%ROWTYPE")
				|| name.equalsIgnoreCase(BlockMetadata.CURSOR_TYPE)) {
			return;
		}
		BlockMetadata.DeclaredType type = new SessionTypes(types, connection).of(declared);
		io.github.rponte.penitent.internal.convert.CompositeType composite = type.composite();
		boolean known = type.isCollection() || composite != null && types.descriptions().typecode(
				new io.github.rponte.penitent.internal.metadata.TypeDescription.TypeName(composite.schema(),
						composite.container(), composite.simpleName()), types.dictionary(connection)).isPresent();
		if (!known) {
			throw new PlsqlMappingException(where.shown() + " is declared as " + name + ", which is no scalar type as"
					+ " PL/SQL spells it, as VARCHAR2(10), NUMBER or CLOB, nor a type the dictionary has: spell its"
					+ " Oracle type, or name the composite or the collection it is");
		}
	}

	/**
	 * A scalar declared with its Oracle type (#602): the Java type must be one that type takes, sent if
	 * {@code sent}, read if {@code read}, as a routine's parameter of that type is checked before the call; and a
	 * {@code JSON}, the database must have.
	 */
	private void requireScalarToFit(Where where, OracleScalar scalar, Class<?> javaType, boolean sent, boolean read,
			Connection connection) {
		String base = scalar.type();
		if (base.equals("VECTOR") || base.equals("BFILE")) {
			// as a routine's parameter of either is refused (#490)
			throw new PlsqlMappingException(where.shown() + " is declared as " + base + ", which Penitent does not"
					+ " carry: declare the type the block converts it from, as a CLOB with "
					+ (base.equals("VECTOR") ? "TO_VECTOR(:x) to send it and FROM_VECTOR(...) to read it"
							: "BFILENAME(:dir, :name) to name the file, or DBMS_LOB to read it"));
		}
		OracleType type = OracleType.of(scalar);
		String unknown = TextConversions.unknownRefusal(scalar, javaType, ConverterLookup.javaTypes(types.converters()));
		if (unknown != null) {
			throw new PlsqlMappingException(where.shown() + " is " + unknown);
		}
		String refusal = sent ? type.refusal(javaType, Direction.SENT) : null;
		if (refusal == null && read) {
			refusal = type.refusal(javaType, Direction.READ);
		}
		if (refusal != null) {
			throw new PlsqlMappingException(where.shown() + " is " + refusal);
		}
		if (scalar.isJson()) {
			SessionTypes.requireJsonType(connection, where.shown(), "declare a String, and convert it in the block");
		}
	}



	/** Which block a failure of the driver was in, for its message: a block has no name of its own. */
	private static String blockOf(Method method) {
		return "the block of " + blockName(method);
	}

	/** The block's method, as {@code Iface.method}, which names it. */
	private static String blockName(Method method) {
		return method.getDeclaringClass().getSimpleName() + "." + method.getName();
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
			Where result = Where.Parameter.ofBlock("result", blockName(method));
			OracleScalar scalar = resultScalarOf(metadata, result);
			if (scalar != null) {
				AppliedConverter applied = RoutineMetadata.converterOfReturn(method, types.converters());
				Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method)
						: applied.databaseType();
				boolean many = Collection.class.isAssignableFrom(received)
						|| (received.isArray() && received != byte[].class);
				if (many || JavaProperties.isComposite(received)) {
					// a scalar's type, declared for a collection or a composite, which it is not (#602)
					throw new PlsqlMappingException(result.shown() + " is declared as " + metadata.resultType()
							+ ", a scalar type, but is " + articled(received) + ": name its composite or collection type"
							+ " in resultType, or return a scalar");
				}
				requireScalarToFit(result, scalar, received, false, true, connection);
			} else if (!metadata.resultType().isBlank()) {
				requireNameOfAType(result, metadata.resultType(), ReturnType.of(method), connection);
				BlockMetadata.DeclaredType declared = sessionTypes.of(metadata.resultType());
				requireResultToFit(method, metadata, declared);
				requireIndexByReadable(":result", declared, ReturnType.genericOf(method));
				sessionTypes.bindingsOf(declared, ReturnType.genericOf(method));
			} else if (resultTypeOf(method).sqlType() == Jdbc.ORACLE_JSON) {
				SessionTypes.requireJsonType(connection, ":result", "declare a String, and assign the JSON text to :result, as in"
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
			Where where = Where.Parameter.ofBlock(name, blockName(method));
			OracleScalar scalar = scalarTypeOf(parameter, where);
			String declared = declaredTypeOf(parameter, sent);
			if (scalar != null) {
				// an output is read, and sent too when it holds a value
				requireScalarToFit(where, scalar, sent, true, output, connection);
			} else if (declared != null && output) {
				// what an output sends, when it holds a value, is checked as it is sent: see bindOutput
				requireNameOfAType(where, declared, carriedClassOf(parameter), connection);
				BlockMetadata.DeclaredType type = sessionTypes.of(declared);
				requireParameterToFit(name, type, carriedClassOf(parameter), carriedTypeOf(parameter));
				requireIndexByReadable("parameter " + name, type, carriedTypeOf(parameter));
				sessionTypes.bindingsOf(type, carriedTypeOf(parameter));
			} else if (declared != null && BlockMetadata.CURSOR_TYPE.equalsIgnoreCase(declared.strip())) {
				// a cursor the block would receive: read, never sent (#358)
				throw new PlsqlMappingException("parameter " + name + " is a cursor, which Penitent reads but never"
						+ " sends: open it in the block, as in declare c sys_refcursor; begin open c for select ...; end;,"
						+ " or send the rows as a TABLE OF collection and open the cursor over table(:rows)");
			} else if (declared != null) {
				requireNameOfAType(where, declared, parameter.getType(), connection);
				BlockMetadata.DeclaredType type = sessionTypes.of(declared);
				requireParameterToFit(name, type, parameter.getType(), parameter.getParameterizedType());
				requireKeysCarried("parameter " + name, type);
				requireNotIndexBy(name, type);
				sessionTypes.requireSendable(name, type, parameter.getParameterizedType());
			} else if (sent == PlsqlJson.class) {
				SessionTypes.requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it"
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



	/** On the parameter or, for a composite, on its class. A collection is not named by its element's class. */
	private static String declaredTypeOf(java.lang.reflect.Parameter parameter, Class<?> javaType) {
		PlsqlType onParameter = parameter.getAnnotation(PlsqlType.class);
		if (onParameter != null) {
			// a scalar's type is the slot's own, not a composite's to resolve (#602)
			return namesScalar(onParameter.value()) ? null : onParameter.value();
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


	/** {@code :result}'s type, a scalar's, the one its Java type maps to: see {@link CallPlan#blockTypeOf} (#601). */
	private OracleType resultTypeOf(Method method) {
		AppliedConverter applied = scalarInBlock(RoutineMetadata.converterOfReturn(method, types.converters()), method);
		return CallPlan.blockTypeOf(applied == null ? ReturnType.of(method) : applied.databaseType(),
				BooleanStrategy.declaresLiterals(method.getAnnotation(PlsqlBoolean.class)));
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
	 * An {@code INDEX BY} read as a routine's is (#359): an {@code INDEX BY VARCHAR2} not at all, since JDBC carries
	 * its values but not its keys, and no {@code ZonedDateTime} element, which the driver reads as {@code null}, nor a
	 * {@code DATE}'s or a {@code TIMESTAMP}'s read from the driver's own types (#639). Before, a block read them
	 * without a word.
	 */
	private static void requireIndexByReadable(String what, BlockMetadata.DeclaredType type,
			java.lang.reflect.Type generic) {
		if (!type.isIndexBy()) {
			return;
		}
		requireKeysCarried(what, type);
		String refusal = RoutineValidation.indexByRefusal(RoutineMetadata.elementClassOf(generic),
				type.collection().elementTypeName());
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


}
