package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.Caches;
import io.github.rponte.penitent.internal.binding.TypeBinding;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.log.CallListener;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.CallPlan;
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.OutParameters;
import io.github.rponte.penitent.internal.metadata.ReturnType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineSignatures;
import io.github.rponte.penitent.internal.metadata.RoutineValidation;

/**
 * The call of a procedure or function: its signature comes from the dictionary, is checked against
 * the method once, and then each call binds by position, or by name with {@link PlsqlBind#BY_NAME}.
 */
final class RoutineCall {

	private final Class<?> type;
	private final PlsqlBind defaultBind;
	private final TypeCache types;
	private final ValueEncoder encoder;
	private final ValueDecoder decoder;

	/** Per instance, for the same reason as {@link TypeCache}. */
	private final ConcurrentMap<Method, RoutineMetadata> routines = new ConcurrentHashMap<>();

	/** Each method's call plan, built once per description and driver (#160). */
	private final CallPlans<CallPlan> plans = new CallPlans<>();

	/** Where the package, or the standalone routines, were found: resolved once, not per method (#169). */
	private final RoutineMetadata.Names names = new RoutineMetadata.Names();

	/**
	 * The signatures of the routines the interface maps, read in one query on the first call of any method, or by
	 * validate, and kept while the proxy lives (#169): by owner and package, since an {@code @PlsqlSchema} interface's
	 * routines may resolve to more than one owner, each read in a query of its own. Each method is still described
	 * from them when it is first used. No lock is held while reading them: two threads may both read, and the first
	 * stored wins, as in {@link Caches}.
	 */
	private final ConcurrentMap<SignaturesOf, RoutineSignatures> signatures = new ConcurrentHashMap<>();

	/** Whose signatures: an owner, and its package or {@code null} for the routines outside one. */
	private record SignaturesOf(String owner, String packageName) {
	}

	/** The names of the routines the interface's methods call, for {@link #signatures}. */
	private final List<String> routineNames;

	/**
	 * The routines read again after a call failed as if they had changed, and found the same: the error was the
	 * routine's own, such as a {@code PLS-00306} of its dynamic PL/SQL (#165). For {@link #RECHECK_AFTER_NANOS}, a
	 * failure of that kind does not read the dictionary again, so that a routine that keeps failing so does not cost a
	 * describe on every call; after it, the next one does, and a real change made meanwhile is still noticed.
	 */
	private final ConcurrentMap<Method, Unchanged> unchanged = new ConcurrentHashMap<>();

	/**
	 * How long a routine read again and found the same is not read again for a failure of that kind: one second, fixed
	 * on purpose, not a setting (#165).
	 *
	 * <p><b>What it bounds.</b> A routine that keeps failing with {@code PLS-00306}, {@code PLS-00222} or
	 * {@code PLS-00302} of its own, as from its dynamic PL/SQL, read the dictionary again on every call: a describe's
	 * queries per failing call, under load, while something is already wrong. With this window, at most one read a
	 * second per method, whatever the rate of calls.
	 *
	 * <p><b>What it costs.</b> A real change of the routine made within the second after such a read is noticed at
	 * the first failure after the second has passed, not at once: until then, the failures go as Oracle says them.
	 * Only failures of those three errors wait; a call that works, or another error, is not affected.
	 *
	 * <p><b>Why fixed.</b> Neither end needs tuning: shorter brings back a read per failing call under load, and longer
	 * only delays noticing a change. HikariCP makes the same trade with a fixed window, 500 ms, in which a connection
	 * used a moment ago is not validated again. A setting would ask every user to choose a number that only matters
	 * while a routine keeps failing.
	 */
	private static final long RECHECK_AFTER_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(1);

	/** {@code routine}, as read again at {@code at}, from {@link System#nanoTime()}, and found the same. */
	private record Unchanged(RoutineMetadata routine, long at) {
	}

	RoutineCall(Class<?> type, PlsqlBind defaultBind, TypeCache types, ValueEncoder encoder, ValueDecoder decoder) {
		this.type = type;
		this.defaultBind = defaultBind;
		this.types = types;
		this.encoder = encoder;
		this.decoder = decoder;
		this.routineNames = java.util.Arrays.stream(type.getMethods())
				.filter(m -> !m.isDefault() && !java.lang.reflect.Modifier.isStatic(m.getModifiers())
						&& !m.isAnnotationPresent(PlsqlBlock.class))
				.map(RoutineCall::routineName).distinct().toList();
	}

	/** The routine a method calls: its {@code @PlsqlRoutine}, or its name, as {@code calculateFreight}. */
	private static String routineName(Method method) {
		PlsqlRoutine named = method.getAnnotation(PlsqlRoutine.class);
		return named != null ? RoutineMetadata.normalize(named.value()) : RoutineMetadata.toRoutineName(method.getName());
	}

	Object call(Method method, Object[] arguments, Connection connection) {
		// described before this call, or from signatures read before it: a failure may then be a change since (#165)
		boolean described = routines.containsKey(method) || !signatures.isEmpty();
		RoutineMetadata routine = Caches.get(routines, method, m -> describe(m, connection, false));
		requireToAgree(method, routine, arguments.length);
		checkTypes(method, routine, connection);
		try {
			return call(routine, method, arguments, ReturnType.of(method) != void.class, connection);
		} catch (SqlFailure e) {
			SQLException cause = e.failure().cause();
			if (cause.getErrorCode() == UNRESOLVED_TYPE || cause.getErrorCode() == INVALID_NAME_PATTERN) {
				new RoutineValidation(routine).explainUndescribableJson(method, types.descriptions(),
						types.dictionary(connection), cause);
			}
			throw StaleTypes.explained(described ? explainChange(method, routine, cause, connection, e) : e);
		}
	}

	/** {@code ORA-17060}: the driver could not describe a type, such as a RECORD with a JSON field. */
	private static final int UNRESOLVED_TYPE = 17060;

	/** {@code ORA-17074}: the driver could not resolve a type's name, such as a collection of JSON. */
	private static final int INVALID_NAME_PATTERN = 17074;

	/** Oracle's errors that a call with a signature the routine no longer has raises, from its {@code PLS-} code. */
	private static final List<String> SIGNATURE_CHANGED = List.of("PLS-00306", "PLS-00222", "PLS-00302");

	/**
	 * A call described before failed as if the routine, or a type it takes, had changed in the database since, as a
	 * deploy under a running application does. The routine, or the types, are described again, so that the cache holds
	 * them as they are now; if the method no longer fits, the error says so as a new proxy would, naming the change.
	 * The call is not repeated: it failed, and only the caller knows whether it may run again. If the method still
	 * fits a signature that changed, as a parameter renamed binding by position does, the failure says so, with
	 * Oracle's error after it and as its cause (#165). If the routine read again is the same, the error is the
	 * routine's own and goes on as it is, and for a short while such failures do not read the dictionary again (see
	 * {@link #unchanged}). So it does if the dictionary cannot be read, as when the error closed the connection, which
	 * 21c does: the cache is already cleared, and the next call reads it again.
	 */
	private SqlFailure explainChange(Method method, RoutineMetadata routine, SQLException cause, Connection connection,
			SqlFailure failure) {
		String message = String.valueOf(cause.getMessage());
		if (SIGNATURE_CHANGED.stream().anyMatch(message::contains)) {
			Unchanged last = unchanged.get(method);
			if (last != null && last.routine() == routine && System.nanoTime() - last.at() < RECHECK_AFTER_NANOS) {
				// read again a moment ago, and the same: the routine's own error, as Oracle says it
				return failure;
			}
			routines.remove(method, routine);
			// a deploy may also have moved the package, or pointed a synonym elsewhere; and the types read again
			names.clear();
			types.uncheck(method);
			RoutineMetadata fresh;
			try {
				fresh = Caches.get(routines, method, m -> describe(m, connection, true));
				requireToAgree(method, fresh, method.getParameterCount());
			} catch (PlsqlMappingException e) {
				throw new PlsqlMappingException(routine.qualifiedName() + " changed since this proxy described it: "
						+ e.getMessage(), cause);
			} catch (SqlFailure unreadable) {
				routines.remove(method);
				return failure;
			}
			if (fresh.equals(routine)) {
				unchanged.put(method, new Unchanged(fresh, System.nanoTime()));
				return failure;
			}
			unchanged.remove(method);
			// the method fits the new signature: the next call uses it; this one, which did not run, says so first,
			// with Oracle's error after it, as its cause and with its code, so that it does not read as a broken package
			return new SqlFailure(failure.failure().sql(), new SQLException(routine.qualifiedName()
					+ " changed since this proxy described it, and was described again: the call did not run, and the"
					+ " next one uses the new signature. "
					+ fresh.repointedFrom(routine).map(moved -> moved + ". ").orElse("")
					+ "Parameters before: " + routine.parameters() + "; now: "
					+ fresh.parameters() + ". " + cause.getMessage(), cause.getSQLState(), cause.getErrorCode(), cause),
					failure.failure().phase());
		} else if (StaleTypes.OLDER_SHAPE.contains(cause.getErrorCode())) {
			types.clear();
			try {
				validate(method, connection);
			} catch (PlsqlMappingException e) {
				throw new PlsqlMappingException("a type of " + routine.qualifiedName()
						+ " changed since this proxy described it: " + e.getMessage(), cause);
			} catch (SqlFailure unreadable) {
				types.clear();
			}
		}
		return failure;
	}

	/**
	 * {@code value}, as the return value of {@code method}, encoded as a call would decode it backwards: through the
	 * method's converter and its {@code @PlsqlBoolean}, an {@code Optional} unwrapped. For a tool that writes the value
	 * elsewhere, such as the mocks of {@code penitent-test}, which write it as PL/SQL; a call never sends it.
	 */
	Object encodeReturn(Method method, Object value, Connection connection) throws SQLException {
		RoutineMetadata routine = describeOnce(method, connection);
		Argument target = routine.returnValue().orElseThrow(() -> new PlsqlMappingException(
				routine.qualifiedName() + " returns no value"));
		Object unwrapped = value instanceof java.util.Optional<?> optional ? optional.orElse(null) : value;
		Object converted = textOfDocument(converted(RoutineMetadata.converterOfReturn(method, types.converters()),
				unwrapped, "the return value", routine));
		if (!target.isJson() && !target.isStruct() && !target.isCollection()) {
			// a stub's value follows the rules a call's does (#199)
			converted = TextConversions.toSend(converted, scalarOf(target), "the return value of "
					+ routine.qualifiedName());
		}
		if (target.isJson()) {
			// a JSON value as its text, checked and written as a parameter's is (see toDatabase): a stub refuses what a
			// call refuses, and a Map, a List or a scalar becomes its text
			try {
				converted = JsonCodec.text(converted);
			} catch (ScalarCodec.ConversionException e) {
				throw new PlsqlMappingException("the return value of " + routine.qualifiedName() + ": " + e.getMessage(),
						e);
			}
		}
		Object encoded = encoder.encodeForWriting(converted, target, method.getAnnotation(PlsqlBoolean.class),
				routine.schema(), connection);
		if (!target.isJson() && !target.isStruct() && !target.isCollection()) {
			// a value the routine could not return, as a call could not send it (#460)
			DatabaseCharset.requireHeld(encoded, scalarOf(target), "the return value of " + routine.qualifiedName(),
					connection);
		}
		return encoded;
	}

	/**
	 * {@code value}, given for the {@code index}-th Java parameter of {@code method}, encoded as a call would send it to
	 * the Oracle parameter that Java parameter binds, by position or by name: through its converter and its
	 * {@code @PlsqlBoolean}. For a tool that writes the value elsewhere, as {@link #encodeReturn}.
	 */
	Object encodeParameter(Method method, int index, Object value, Connection connection) throws SQLException {
		RoutineMetadata routine = describeOnce(method, connection);
		Argument target = routine.parameters().get(index);
		java.lang.reflect.Parameter javaParameter = method.getParameters()[index];
		Object encoded = encoder.encodeForWriting(toDatabase(value, method, javaParameter, target, routine), target,
				javaParameter.getAnnotation(PlsqlBoolean.class), routine.schema(), connection);
		if (!target.isJson() && !target.isStruct() && !target.isCollection()) {
			// a value a call could not send (#460)
			DatabaseCharset.requireHeld(encoded, scalarOf(target), target.name() + " of " + routine.qualifiedName(),
					connection);
		}
		return encoded;
	}

	/**
	 * What a comparison by value of the {@code index}-th Java parameter of {@code method} leaves out (see
	 * {@link TypeBinding#leftOut}): of an object type or a record, from it down; of a collection, from each of its
	 * elements down, a {@code "*"} for each level. Nothing for a scalar, or a value a converter writes, which have no
	 * fields; and {@code fields} named for one are refused.
	 */
	List<List<String>> leftOut(Method method, int index, List<String> fields, Connection connection) {
		RoutineMetadata routine = describeOnce(method, connection);
		Argument parameter = routine.parameters().get(index);
		java.lang.reflect.Parameter javaParameter = method.getParameters()[index];
		if (RoutineMetadata.converterOf(method, javaParameter, types.converters()) == null) {
			if (parameter.isStruct()) {
				return types.binding(javaParameter.getType(), parameter.compositeType(routine.schema()), connection)
						.leftOut(fields);
			}
			if (parameter.isCollection()) {
				return elementsLeftOut(types.collectionType(parameter, routine.schema(), connection),
						RoutineMetadata.elementTypeOf(javaParameter.getParameterizedType()), fields, parameter.name(),
						connection);
			}
		}
		if (!fields.isEmpty()) {
			throw new IllegalArgumentException(parameter.name() + " holds no fields: it is " + parameter.dataType());
		}
		return List.of();
	}

	private List<List<String>> elementsLeftOut(CollectionType collection, java.lang.reflect.Type element,
			List<String> fields, String name, Connection connection) {
		List<List<String>> paths = List.of();
		if (collection.compositeElement() != null && element instanceof Class<?> elementClass) {
			paths = types.binding(elementClass, collection.compositeElement(), connection).leftOut(fields);
		} else if (collection.collectionElement() != null && element != null) {
			paths = elementsLeftOut(collection.collectionElement(), RoutineMetadata.elementTypeOf(element), fields, name,
					connection);
		} else if (!fields.isEmpty()) {
			throw new IllegalArgumentException("the elements of " + name + " hold no fields: they are "
					+ collection.innermost().scalarElement());
		}
		List<List<String>> prefixed = new java.util.ArrayList<>();
		for (List<String> path : paths) {
			List<String> withElement = new java.util.ArrayList<>(List.of("*"));
			withElement.addAll(path);
			prefixed.add(List.copyOf(withElement));
		}
		return prefixed;
	}

	/**
	 * Whether the {@code index}-th Java parameter of {@code method} goes to the database as a JSON document: a
	 * {@code PlsqlJson}, or a {@code PlsqlOut} of one, or a value whose converter's database type is {@code PlsqlJson}
	 * (#325). Its Java side only: in a {@code VARCHAR2} or a {@code CLOB}, the document goes as its text, which a tool
	 * such as the mocks then compares as a document, not as text.
	 */
	boolean sendsJsonDocument(Method method, int index) {
		java.lang.reflect.Parameter javaParameter = method.getParameters()[index];
		java.lang.reflect.Type declared = OutParameters.isDeclaredBy(javaParameter)
				? OutParameters.valueTypeOf(javaParameter) : javaParameter.getType();
		if (declared == io.github.rponte.penitent.json.PlsqlJson.class) {
			return true;
		}
		AppliedConverter applied = RoutineMetadata.converterOf(method, javaParameter, types.converters());
		return applied != null && !applied.elementWise()
				&& applied.databaseType() == io.github.rponte.penitent.json.PlsqlJson.class;
	}

	/** What a call of {@code method} would run: the routine, its owner and the version that fits the method. */
	RoutineMetadata describeOnce(Method method, Connection connection) {
		RoutineMetadata routine = Caches.get(routines, method, m -> describe(m, connection, false));
		requireToAgree(method, routine, method.getParameterCount());
		return routine;
	}

	/**
	 * Everything a call would check, without calling: the signature, the method against it, and the
	 * composite types the method declares, all the way down. What stays for the call is what depends
	 * on a value: a cursor's columns, and a composite sent as a subclass of the declared type.
	 */
	void validate(Method method, Connection connection) {
		describeToValidate(method, connection);
		checkTypes(method, connection);
	}

	/** The first half of {@link #validate}: the routine, read and checked against the method's parameters. */
	void describeToValidate(Method method, Connection connection) {
		RoutineMetadata routine = Caches.get(routines, method, m -> describe(m, connection, false));
		requireToAgree(method, routine, method.getParameterCount());
	}

	/** The second half of {@link #validate}, once {@link #describeToValidate} passed: the types, all the way down. */
	void checkTypes(Method method, Connection connection) {
		checkTypes(method, Caches.get(routines, method, m -> describe(m, connection, false)), connection);
	}

	/**
	 * Checks, all the way down, the composites and collections {@code method} reads and sends, whatever the values:
	 * on its first call, and with {@code validate}, which so agree, always (#178). What it sends, an {@code IN} or an
	 * {@code IN OUT}, is checked as written too. Once per method, until the proxy's types are read again.
	 */
	private void checkTypes(Method method, RoutineMetadata routine, Connection connection) {
		if (types.checked(method)) {
			return;
		}
		// which fields are NOT NULL, of every RECORD the method sends, in one round trip, before the checks ask type by
		// type (#479)
		askNotNull(List.of(method), connection);
		java.lang.reflect.Parameter[] javaParameters = method.getParameters();
		List<Argument> parameters = routine.parameters();
		for (int i = 0; i < javaParameters.length; i++) {
			Argument parameter = parameters.get(i);
			if (parameter.isIn() && parameter.isCollection()) {
				requireBooleanElementsSent(types.collectionType(parameter, routine.schema(), connection),
						parameter.name() + " of " + routine.qualifiedName(), connection);
			}
			if (parameter.isOut()) {
				JavaTarget target = JavaTarget.ofOut(method, javaParameters[i], parameter, types.converters());
				requireReadable(target, parameter, routine, connection);
				if (parameter.isIn() && target.converter() == null) {
					// an IN OUT is sent too, so a class that may not be written is refused, as the call would
					resolveComposites(target.type(), target.generic(), parameter, routine.schema(), connection, true);
				}
			} else if (RoutineMetadata.converterOf(method, javaParameters[i], types.converters()) == null) {
				resolveComposites(javaParameters[i].getType(), javaParameters[i].getParameterizedType(), parameter,
						routine.schema(), connection, true);
			}
		}
		if (routine.returnValue().isPresent()) {
			requireReadable(JavaTarget.ofReturn(method, types.converters()), routine.returnValue().get(), routine,
					connection);
		}
		types.markChecked(method);
	}

	/**
	 * Asks which fields are {@code NOT NULL} of every package RECORD that {@code methods} send, nested ones and
	 * collections' elements included, in one round trip (#479), ahead of the checks that would ask type by type: for a
	 * method's first call, and for {@code validate}, of every method of the interface. A method that does not map is
	 * left to its checks, which say why.
	 */
	void askNotNull(List<Method> methods, Connection connection) {
		List<TypeBinding> sent = new java.util.ArrayList<>();
		for (Method method : methods) {
			try {
				sent.addAll(sentBindings(method, Caches.get(routines, method, m -> describe(m, connection, false)),
						connection));
			} catch (PlsqlMappingException e) {
				// the method's own checks refuse it, naming what does not map
			}
		}
		if (!sent.isEmpty()) {
			TypeBinding.askNotNull(sent, connection);
		}
	}

	/** The bindings of the composites {@code method} sends, an {@code IN} or an {@code IN OUT}, as checkTypes finds them. */
	private List<TypeBinding> sentBindings(Method method, RoutineMetadata routine, Connection connection) {
		List<TypeBinding> sent = new java.util.ArrayList<>();
		java.lang.reflect.Parameter[] javaParameters = method.getParameters();
		List<Argument> parameters = routine.parameters();
		for (int i = 0; i < javaParameters.length && i < parameters.size(); i++) {
			Argument parameter = parameters.get(i);
			if (!parameter.isIn()) {
				continue;
			}
			if (parameter.isOut()) {
				JavaTarget target = JavaTarget.ofOut(method, javaParameters[i], parameter, types.converters());
				if (target.converter() == null) {
					sent.addAll(bindingsOf(target.type(), target.generic(), parameter, routine.schema(), connection));
				}
			} else if (RoutineMetadata.converterOf(method, javaParameters[i], types.converters()) == null) {
				sent.addAll(bindingsOf(javaParameters[i].getType(), javaParameters[i].getParameterizedType(), parameter,
						routine.schema(), connection));
			}
		}
		return sent;
	}

	/** The binding of a composite argument, or of a collection's composite elements at any depth; none otherwise. */
	private List<TypeBinding> bindingsOf(Class<?> javaType, java.lang.reflect.Type generic, Argument argument,
			String schema, Connection connection) {
		if (argument.isStruct()) {
			return List.of(types.binding(javaType, argument.compositeType(schema), connection));
		}
		if (argument.isCollection()) {
			CollectionType collection = types.collectionType(argument, schema, connection);
			java.lang.reflect.Type element = RoutineMetadata.elementTypeOf(generic);
			while (element != null && collection.compositeElement() == null && collection.collectionElement() != null) {
				collection = collection.collectionElement();
				element = RoutineMetadata.elementTypeOf(element);
			}
			if (collection.compositeElement() != null && element instanceof Class<?> elementClass) {
				return List.of(types.binding(elementClass, collection.compositeElement(), connection));
			}
		}
		return List.of();
	}

	/** What reading the value back would check first, and the composites it would land in. */
	private void requireReadable(JavaTarget target, Argument argument, RoutineMetadata routine, Connection connection) {
		if (argument.isCursor()) {
			ValueDecoder.requireList(target, routine.qualifiedName(), "a cursor");
		} else if (argument.isCollection()) {
			ValueDecoder.requireList(target, routine.qualifiedName(), "a collection");
		}
		if (target.converter() == null) {
			resolveComposites(target.type(), target.generic(), argument, routine.schema(), connection, false);
		}
	}

	private void requireToAgree(Method method, RoutineMetadata routine, int argumentCount) {
		RoutineValidation validation = new RoutineValidation(routine);
		validation.requireArity(argumentCount);
		validation.requireOutParametersToAgree(method);
		validation.requireTemporalTypesToAgree(method, types.converters());

		if (ReturnType.of(method) != void.class) {
			validation.requireFunction();
		} else {
			validation.requireProcedure();
		}
	}

	/**
	 * A composite, or a collection of composites at any depth, with the Java type the method declares for it; if
	 * {@code sent}, as a value written, an {@code IN} or an {@code IN OUT}.
	 */
	private void resolveComposites(Class<?> javaType, java.lang.reflect.Type generic, Argument argument,
			String schema, Connection connection, boolean sent) {
		if (argument.isStruct()) {
			TypeBinding binding = types.binding(javaType, argument.compositeType(schema), connection);
			if (sent) {
				binding.requireSendable(DriverProfile.of(connection), connection);
			} else {
				binding.requireReadable();
			}
		} else if (argument.isCollection()) {
			CollectionType collection = types.collectionType(argument, schema, connection);
			if ("JSON".equals(collection.scalarElement())) {
				throw new PlsqlMappingException((argument.isReturnValue() ? "the return value" : argument.name()) + " is "
						+ RoutineValidation.JSON_COLLECTION);
			}
			resolveElements(collection, RoutineMetadata.elementTypeOf(generic), connection, sent);
		}
	}

	/**
	 * A collection of {@code BOOLEAN} sent, or a collection of them, at any depth: refused with drivers before 23,
	 * which send each element that is not null as {@code TRUE}, on the first call and by {@code validate} (#224).
	 */
	private static void requireBooleanElementsSent(CollectionType collection, String parameter,
			Connection connection) {
		if (collection.holdsBooleans()) {
			String refusal = DriverProfile.of(connection).booleanElementsRefusal(collection.innermost().bindName());
			if (refusal != null) {
				throw new PlsqlMappingException(parameter + ": " + refusal);
			}
		}
	}

	private void resolveElements(CollectionType collection, java.lang.reflect.Type element, Connection connection,
			boolean sent) {
		if (element == null) {
			return;
		}
		if (collection.compositeElement() != null && element instanceof Class<?> elementClass) {
			TypeBinding binding = types.binding(elementClass, collection.compositeElement(), connection);
			if (sent) {
				binding.requireSendable(DriverProfile.of(connection), connection);
			} else {
				binding.requireReadable();
			}
		} else if (collection.collectionElement() != null) {
			resolveElements(collection.collectionElement(), RoutineMetadata.elementTypeOf(element), connection, sent);
		}
	}

	/**
	 * A routine's call passes every parameter of the method: one the call leaves out, {@code @PlsqlTransient}, only a
	 * block can have, whose text says what it uses (#352). Refused before the dictionary is read.
	 */
	private static void requireNoTransientParameter(Method method) {
		for (java.lang.reflect.Parameter parameter : method.getParameters()) {
			if (io.github.rponte.penitent.internal.metadata.BlockMetadata.isTransient(parameter)) {
				throw new PlsqlMappingException("parameter "
						+ io.github.rponte.penitent.internal.metadata.BlockMetadata.labelOf(method, parameter)
						+ " is @PlsqlTransient, which only a"
						+ " @PlsqlBlock method takes: a routine's call passes every parameter; remove the parameter, or"
						+ " the mark");
			}
		}
	}

	/**
	 * {@code method}'s routine, from the interface's signatures, read once, or, if {@code fresh}, as after a call
	 * failed as if it had changed, from the dictionary as it is now, for this routine alone.
	 */
	private RoutineMetadata describe(Method method, Connection connection, boolean fresh) {
		requireNoTransientParameter(method);
		// from the proxy's interface, not the one declaring the method: that may be an inherited one, without the annotation
		PlsqlPackage pkg = type.getAnnotation(PlsqlPackage.class);
		PlsqlSchema container = type.getAnnotation(PlsqlSchema.class);

		String declaredSchema = pkg != null ? pkg.schema() : container.value();
		String schema = declaredSchema.isBlank() ? null : RoutineMetadata.normalize(declaredSchema);
		// without a package, the routine lives directly in the schema
		String packageName = pkg != null ? RoutineMetadata.normalize(pkg.value()) : null;
		PlsqlBind declared = pkg != null ? pkg.bind() : container.bind();
		PlsqlBind bind = declared == PlsqlBind.DEFAULT ? defaultBind : declared;

		String routineName = routineName(method);

		long start = System.nanoTime();
		Dictionary dictionary = types.dictionary(connection);
		RoutineMetadata routine;
		RoutineMetadata.Target target = null;
		RoutineSignatures listed = null;
		// fresh, the routine is read below on its own, as it is now
		if (!fresh && packageName != null) {
			target = RoutineMetadata.target(dictionary, names, schema, packageName, routineName);
			Long number = target.objectNumber();
			listed = signaturesOf(target, routineNames, number == null ? java.util.Map.of()
					: routineNames.stream().collect(java.util.stream.Collectors.toMap(n -> n, n -> number, (a, b) -> a)),
					dictionary);
		} else if (!fresh) {
			// every routine of the interface resolved at once: each to its owner, and its real name
			java.util.Map<String, RoutineMetadata.Target> targets = RoutineMetadata.targets(dictionary, names, schema,
					routineNames);
			target = targets.get(routineName);
			if (target != null) {
				String owner = target.owner();
				List<RoutineMetadata.Target> owners = targets.values().stream().filter(t -> t.owner().equals(owner))
						.toList();
				java.util.Map<String, Long> numbers = new java.util.HashMap<>();
				owners.stream().filter(t -> t.objectNumber() != null)
						.forEach(t -> numbers.put(t.routine(), t.objectNumber()));
				listed = signaturesOf(target, owners.stream().map(RoutineMetadata.Target::routine).toList(), numbers,
						dictionary);
			}
		}
		if (target != null) {
			// its arguments may name the columns of another package's cursor it takes, before 19c (#382)
			types.namedAlsoBy(target.owner(), target.packageName());
			dictionary.namedAlsoBy(target.owner(), target.packageName());
		}
		if (listed != null && listed.of(target.routine()).isPresent()) {
			routine = RoutineMetadata.of(dictionary, target, listed, method, types.converters(),
					bind == PlsqlBind.BY_NAME);
		} else {
			// a routine the signatures do not list is read on its own, as it is now: it may not exist, it may have been
			// created since they were read, or it may be a procedure without arguments, which has no rows to list
			routine = target != null
					? RoutineMetadata.read(dictionary, target, method, types.converters(), bind == PlsqlBind.BY_NAME)
					: RoutineMetadata.read(dictionary, names, schema, packageName, routineName, method,
							types.converters(), bind == PlsqlBind.BY_NAME);
		}
		// a wrong arity has its own message, at call time
		if (method.getParameterCount() <= routine.parameters().size()) {
			RoutineValidation validation = new RoutineValidation(routine);
			validation.requireCursorsNotSent(method);
			validation.requireNoXmlType(method, dictionary.database());
			validation.requireTypesCarried(method.getParameterCount());
			// before any check reads Object as a class of properties, or a value's class as its type (#441)
			validation.requireNoObject(method, types.converters());
			// an element's type first: a text read into a date is refused whatever else the collection has (#199)
			validation.requireTemporalElementsToAgree(method, types.descriptions(), dictionary, types.converters());
			validation.requireCollectionsToBeSupported(method, types.descriptions(), dictionary, types.converters());
			validation.requireConvertersToFit(method, types.descriptions(), dictionary, types.converters());
			validation.requireNestingToAgree(method, types.descriptions(), dictionary);
			validation.requireJsonTypesToFit(method, types.converters());
		}
		CallLog.described(routine.qualifiedName(), start);
		return routine;
	}

	/**
	 * The signatures of {@code routines}, at {@code target}'s owner and package, read now if they were not, by the
	 * numbers of the objects they are in (#378): if the package now resolves elsewhere, they are another owner's or
	 * package's, and read as well.
	 */
	private RoutineSignatures signaturesOf(RoutineMetadata.Target target, List<String> routines,
			java.util.Map<String, Long> objectNumbers, Dictionary dictionary) {
		SignaturesOf key = new SignaturesOf(target.owner(), target.packageName());
		RoutineSignatures known = signatures.get(key);
		if (known != null) {
			return known;
		}
		RoutineSignatures read = dictionary.signatures(target.owner(), target.packageName(), routines, objectNumbers);
		// none found, as before the package is deployed: nothing worth keeping
		if (read.isEmpty()) {
			return read;
		}
		RoutineSignatures raced = signatures.putIfAbsent(key, read);
		return raced != null ? raced : read;
	}

	private Object call(RoutineMetadata routine, Method method, Object[] args, boolean expectsResult,
			Connection connection) {
		// a type that the driver does not know, such as JSON with driver 19, is converted in the database
		DriverProfile profile = DriverProfile.of(connection);
		Carriers carriers = Carriers.of(profile);
		CallPlan plan = plans.of(method, routine, profile, p -> routine.callPlan(args.length, expectsResult, carriers));
		CallListener log = CallLog.routine(routine.qualifiedName(), method, plan.statement());
		try {
			Object result = call(routine, method, args, expectsResult, connection, plan, log, carriers);
			log.afterSuccess();
			return result;
		} catch (RuntimeException e) {
			log.afterFailure(e);
			throw e;
		}
	}

	private Object call(RoutineMetadata routine, Method method, Object[] args, boolean expectsResult,
			Connection connection, CallPlan plan, CallListener log, Carriers carriers) {
		List<Argument> parameters = routine.parameters();
		String sql = plan.statement().sql();

		try (CallableStatement statement = connection.prepareCall(sql)) {

			if (expectsResult) {
				try {
					registerOut(statement, plan.result(), routine.returnValue().orElseThrow(), routine.schema(),
							connection, carriers);
				} catch (DriverFailure e) {
					throw bindingFailure(e, "the return value of " + routine.qualifiedName(), sql);
				}
			}
			java.lang.reflect.Parameter[] javaParameters = method.getParameters();
			for (int i = 0; i < args.length; i++) {
				Argument parameter = parameters.get(i);
				CallPlan.Slot slot = plan.slot(i);
				PlsqlBoolean literals = javaParameters[i].getAnnotation(PlsqlBoolean.class);
				try {
					if (parameter.isOut()) {
						if (args[i] == null) {
							throw new PlsqlMappingException(parameter.name() + " of " + routine.qualifiedName()
									+ " is " + parameter.inOut() + "; pass a PlsqlOut, not null");
						}
						// from 32,767 bytes the driver sends the value as a LOB, and the output must match (#215)
						boolean sentAsLob = false;
						if (parameter.isIn()) {
							Object bound = bindValue(statement, slot.in(), toDatabase(((PlsqlOut<?>) args[i]).get(),
									method, javaParameters[i], parameter, routine), parameter, literals, routine,
									connection, log, carriers);
							sentAsLob = PlsqlSizes.sentAsLob(bound, parameter, connection);
						}
						if (sentAsLob) {
							statement.registerOutParameter(slot.out(), parameter.dataType().endsWith("RAW") ? Types.BLOB
									: Types.CLOB);
						} else {
							registerOut(statement, slot.out(), parameter, routine.schema(), connection, carriers);
						}
					} else {
						bindValue(statement, slot.in(), toDatabase(args[i], method, javaParameters[i], parameter,
								routine), parameter, literals, routine, connection, log, carriers);
					}
				} catch (DriverFailure e) {
					throw bindingFailure(e, parameter.name() + " of " + routine.qualifiedName(), sql);
				}
			}

			log.beforeExecute();
			try {
				Jdbc.execute(statement, sql, routine.qualifiedName());
			} catch (SqlFailure e) {
				throw RefusedAtTheCall.explained(e, routine, args);
			}
			try {
				readOutParameters(statement, routine, method, args, plan, connection, log);
				log.afterOuts();
				if (!expectsResult) {
					return null;
				}
				try {
					return decoder.decodeValue(statement, plan.result(), routine.returnValue().orElseThrow(),
							JavaTarget.ofReturn(method, types.converters()), routine, connection, log, null);
				} catch (ScalarCodec.ConversionException e) {
					throw new PlsqlMappingException("the return value of " + routine.qualifiedName() + ": "
							+ e.getMessage(), e);
				}
			} catch (SQLException e) {
				throw new SqlFailure(sql, e, PlsqlFailure.Phase.RESULT);
			} catch (DriverFailure e) {
				throw e.ofCall(routine.qualifiedName(), sql, PlsqlFailure.Phase.RESULT);
			}
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.PREPARATION);
		} catch (DriverFailure e) {
			// preparing or closing the statement
			throw e.ofCall(routine.qualifiedName(), sql, e.operation().endsWith(".close") ? PlsqlFailure.Phase.RESULT
					: PlsqlFailure.Phase.PREPARATION);
		}
	}

	/**
	 * A failure of the driver while binding {@code what}: a value it refused, with the connection kept, or, for a
	 * round trip such as writing a temporary LOB, its own failure, with the connection discarded (see
	 * {@link DriverFailure}).
	 */
	static RuntimeException bindingFailure(DriverFailure e, String what, String sql) {
		return e.inBinding() ? e.ofBinding(what) : e.ofCall(what, sql, PlsqlFailure.Phase.PREPARATION);
	}

	/**
	 * The value that actually goes to the database. A whole collection that is null does not go through the converter.
	 * A JSON value goes as its text, which {@link JsonCodec#text} writes from a {@code Map}, a {@code List} or a scalar.
	 */
	private Object toDatabase(Object value, Method method, java.lang.reflect.Parameter javaParameter,
			Argument parameter, RoutineMetadata routine) {
		Object converted = textOfDocument(converted(RoutineMetadata.converterOf(method, javaParameter,
				types.converters()), value, parameter.name(), routine));
		if (!parameter.isJson()) {
			// a scalar of another kind than its target's, converted in Java or refused, whatever the session (#199)
			return parameter.isStruct() || parameter.isCollection() ? converted
					: TextConversions.toSend(converted, scalarOf(parameter),
							parameter.name() + " of " + routine.qualifiedName());
		}
		try {
			return JsonCodec.text(converted);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(parameter.name() + " of " + routine.qualifiedName() + ": " + e.getMessage(),
					e);
		}
	}

	/**
	 * A {@code PlsqlJson} as its text, checked when it was made, which a {@code JSON} argument takes as a text is, and a
	 * {@code VARCHAR2} or a {@code CLOB} as it is (#136); anything else as it is.
	 */
	private static Object textOfDocument(Object value) {
		return value instanceof io.github.rponte.penitent.json.PlsqlJson json ? json.text() : value;
	}

	/** {@code value} through {@code applied}, element by element where it applies to the elements of a list. */
	private static Object converted(AppliedConverter applied, Object value, String what, RoutineMetadata routine) {
		if (applied == null) {
			return value;
		}
		try {
			if (!applied.elementWise()) {
				return applied.toDatabase(value);
			}
			return value == null ? null
					: java.util.Arrays.stream(ValueEncoder.toArray(value)).map(applied::toDatabase).toList().toArray();
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(what + " of " + routine.qualifiedName() + ": " + e.getMessage(), e);
		}
	}

	private void readOutParameters(CallableStatement statement, RoutineMetadata routine, Method method,
			Object[] args, CallPlan plan, Connection connection, CallListener log) throws SQLException {
		List<Argument> parameters = routine.parameters();
		java.lang.reflect.Parameter[] javaParameters = method.getParameters();

		for (int i = 0; i < args.length; i++) {
			if (parameters.get(i).isOut()) {
				JavaTarget target = JavaTarget.ofOut(method, javaParameters[i], parameters.get(i), types.converters());
				try {
					PlsqlOutAccess.set((PlsqlOut<?>) args[i], decoder.decodeValue(statement, plan.slot(i).out(),
							parameters.get(i), target, routine, connection, log, parameters.get(i).name()));
				} catch (ScalarCodec.ConversionException e) {
					throw new PlsqlMappingException(parameters.get(i).name() + " of " + routine.qualifiedName() + ": "
							+ e.getMessage(), e);
				}
			}
		}
	}

	private static void registerOut(CallableStatement statement, int position, Argument argument, String schema,
			Connection connection, Carriers carriers) throws SQLException {
		Optional<Carrier> carrier = carriers.of(argument);
		if (carrier.isPresent()) {
			carrier.get().registerOut(statement, position);
		} else if (argument.isStruct() || argument.isCollection()) {
			statement.registerOutParameter(position, Jdbc.sqlTypeOf(argument),
					bindTypeNameOf(argument, schema, connection));
		} else {
			// the form with a type name is for named types: with an empty name, a RAW yields ORA-17012
			statement.registerOutParameter(position, Jdbc.sqlTypeOf(argument));
		}
	}

	/** The Oracle type of {@code argument}, as {@link TextConversions} decides by. */
	static OracleScalar scalarOf(Argument argument) {
		// a formal parameter's precision is not checked, as Oracle documents, but an INTERVAL's is (#199)
		boolean interval = argument.dataType().startsWith("INTERVAL");
		return new OracleScalar(argument.dataType(), argument.plsType(), interval ? argument.precision() : null,
				interval ? argument.scale() : null);
	}

	/** Binds {@code value} to {@code parameter}, and returns it as bound. */
	private Object bindValue(CallableStatement statement, int position, Object value, Argument parameter,
			PlsqlBoolean literals, RoutineMetadata routine, Connection connection, CallListener log, Carriers carriers)
			throws SQLException {
		String schema = routine.schema();
		Object bindable = encoder.encode(value, parameter, literals, schema, connection);
		// what PL/SQL cannot hold, before the call (#215)
		PlsqlSizes.requireWithin(bindable, parameter, routine.qualifiedName(), connection);
		// a character the database's character set has not, which Oracle would replace, silently (#460)
		// a CLOB's text is checked as it goes in the temporary LOB, which the encoder made of it
		DatabaseCharset.requireHeld(bindable instanceof java.sql.Clob && !(bindable instanceof java.sql.NClob)
				? ScalarCodec.encode(value, ScalarCodec.ValueConversion.DEFAULT) : bindable, scalarOf(parameter),
				parameter.name() + " of " + routine.qualifiedName(), connection);
		log.bound(parameter.name(), bindable);
		Optional<Carrier> carrier = carriers.of(parameter);
		if (bindable == null) {
			bindNull(statement, position, parameter, schema, connection, carriers);
		} else if (carrier.isPresent()) {
			carrier.get().bind(statement, position, bindable);
		} else if (parameter.isBoolean() && bindable instanceof Boolean) {
			statement.setObject(position, bindable, Jdbc.ORACLE_PLSQL_BOOLEAN);
		} else if (parameter.isJson()) {
			// the JSON text, with the JSON type; as plain text, PLS-00306
			bindJson(statement, position, bindable, parameter);
		} else if (ValueEncoder.binaryFloatingPoint(parameter) && bindable instanceof Number number) {
			// bound with its type: as the default NUMBER, a NaN or an infinity fails in the driver
			Jdbc.setBinaryFloatingPoint(statement, position, number, parameter.dataType());
		} else if (bindable instanceof String text
				&& ("NVARCHAR2".equals(parameter.dataType()) || "NCHAR".equals(parameter.dataType()))) {
			// in the national character set, which PL/SQL holds it in, as Oracle recommends: sent in the database's, a
			// text failed above 32,767 bytes there, 10,922 characters of three bytes, though the parameter holds
			// 16,383; and a database of a character set other than Unicode loses what it cannot hold (#215)
			statement.setNString(position, text);
		} else if (parameter.isOut() && "TIMESTAMP WITH LOCAL TIME ZONE".equals(parameter.dataType())) {
			// an IN OUT as the type it is registered with, the instant's local time in the database's zone, as an
			// element's: as a TIMESTAMP WITH TIME ZONE, the driver failed with ORA-17012 (#510). An IN goes as one,
			// which Oracle converts
			statement.setObject(position, io.github.rponte.penitent.internal.convert.OracleTimeZoneCodec
					.forComposite(parameter.dataType(), bindable, connection));
		} else {
			// as the parameter's type, which an IN OUT is registered with (#204)
			statement.setObject(position, ScalarCodec.forDriver(bindable, parameter.dataType()));
		}
		return bindable;
	}

	/**
	 * The JSON text with the JSON type, which drivers 21 and later parse into OSON, Oracle's binary form, before
	 * sending it. The text was already checked ({@code JsonCodec.requireValid}), so what the driver still refuses here
	 * is a limit of the binary form, which each driver sets by version (#140): a key longer than 256 bytes with driver
	 * 21 ("the UTF-8 encoded key length must not be greater than 256 bytes"), or 65,535 with driver 23
	 * ({@code ORA-26338}); and nesting that driver 21 does not handle, as a bare {@code ArrayIndexOutOfBoundsException}
	 * at 10,000 levels, which driver 23 takes. Each becomes a {@code PlsqlMappingException} with the driver's own
	 * message, rather than a runtime exception escaping, or an error that looks like the database's: the library
	 * writes no such limit of its own, so a driver that raises it just works.
	 *
	 * <p>Only the driver's JSON errors are taken: its codes for JSON, {@code ORA-26300} to {@code ORA-26399} with driver
	 * 23 and the internal error {@code ORA-17001} with driver 21, and a runtime exception. Any other failure while
	 * binding goes as it is.
	 */
	static void bindJson(CallableStatement statement, int position, Object text, Argument parameter)
			throws SQLException {
		try {
			statement.setObject(position, text, Jdbc.ORACLE_JSON);
		} catch (DriverFailure e) {
			// behind the boundary, the driver's runtime exception comes marked
			throw refusedJson(parameter, (Exception) e.getCause());
		} catch (RuntimeException e) {
			throw refusedJson(parameter, e);
		} catch (SQLException e) {
			int code = e.getErrorCode();
			if (code == 17001 || (code >= 26300 && code <= 26399)) {
				throw refusedJson(parameter, e);
			}
			throw e;
		}
	}

	private static PlsqlMappingException refusedJson(Argument parameter, Exception cause) {
		return new PlsqlMappingException(parameter.name() + " is Oracle's JSON type, and the driver refused the text"
				+ " while binding it, at a limit of its own: " + cause.getClass().getSimpleName() + ": "
				+ cause.getMessage(), cause);
	}

	/**
	 * A null needs its type: that is what Oracle uses to resolve the version of an overloaded
	 * routine, and without the name a composite or a collection yields {@code PLS-00306}.
	 */
	private static void bindNull(CallableStatement statement, int position, Argument target, String schema,
			Connection connection, Carriers carriers) throws SQLException {
		Optional<Carrier> carrier = carriers.of(target);
		if (carrier.isPresent()) {
			carrier.get().bindNull(statement, position);
		} else if (target.isStruct() || target.isCollection()) {
			statement.setNull(position, Jdbc.sqlTypeOf(target), bindTypeNameOf(target, schema, connection));
		} else {
			statement.setNull(position, Jdbc.sqlTypeOf(target));
		}
	}

	/**
	 * The type name to bind: from the dictionary for a composite or a collection, as the connection names it (see
	 * {@code TypeNameIntegration}), and empty for everything else.
	 */
	private static String bindTypeNameOf(Argument argument, String schema, Connection connection) throws SQLException {
		if (argument.isStruct()) {
			return TypeNameIntegration.compositeNameOf(connection, argument.compositeType(schema));
		}
		return argument.isCollection() ? TypeNameIntegration.collectionNameOf(connection, argument.collectionBindName())
				: argument.typeName();
	}
}
