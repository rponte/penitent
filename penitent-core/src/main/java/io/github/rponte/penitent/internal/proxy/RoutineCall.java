package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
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
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.Caches;
import io.github.rponte.penitent.internal.binding.PackageCollections;
import io.github.rponte.penitent.internal.binding.TypeBinding;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.OracleJson;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.convert.CollectionType;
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
	private final PlanRun run;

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
		this.run = new PlanRun(types, encoder, decoder);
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
		} else if (StaleTypes.OLDER_SHAPE.contains(cause.getErrorCode())
				|| cause.getErrorCode() == StaleTypes.CONNECTION_CLOSED && StaleTypes.carriesTypes(routine)) {
			types.clear();
			try {
				validate(method, connection);
			} catch (PlsqlMappingException e) {
				throw new PlsqlMappingException("a type of " + routine.qualifiedName()
						+ " changed since this proxy described it: " + e.getMessage(), cause);
			} catch (SqlFailure unreadable) {
				types.clear();
				return StaleTypes.explainedLostConnection(failure, routine.qualifiedName());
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
		Object converted = PlanRun.textOfDocument(PlanRun.converted(
				RoutineMetadata.converterOfReturn(method, types.converters()), unwrapped, "the return value", routine));
		// a stub's value follows the rules a call's does, by its type (#199, #606): JSON's text included, a Map, a List
		// or a scalar written as it, a stub refusing what a call refuses
		OracleType type = OracleType.of(scalarOf(target));
		Where.ReturnValue where = new Where.ReturnValue(routine.qualifiedName());
		boolean scalar = !target.isStruct() && !target.isCollection();
		Object encoded;
		try {
			encoded = encoder.encodeForWriting(converted, target, type, where,
					method.getAnnotation(PlsqlBoolean.class), routine.schema(), connection);
		} catch (SQLException e) {
			throw PackageCollections.explained(e, "the return value of " + routine.qualifiedName());
		}
		if (scalar && !(type instanceof OracleJson)) {
			// a value the routine could not return, as a call could not send it (#460)
			DatabaseCharset.requireHeld(encoded, type.declared(), where, connection);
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
		CallPlan.RoutineSlot argument = CallPlan.slot(index, method, method.getParameters()[index], target,
				new StatementLayout.Positions(StatementLayout.Positions.NONE, StatementLayout.Positions.NONE),
				types.converters(), null, routine);
		Object encoded;
		try {
			encoded = encoder.encodeForWriting(PlanRun.toDatabase(value, argument, routine), target,
					argument.type(), argument.where(), argument.literals(), routine.schema(), connection);
		} catch (SQLException e) {
			throw PackageCollections.explained(e, target.name() + " of " + routine.qualifiedName());
		}
		if (!(argument.type() instanceof OracleJson) && !target.isStruct() && !target.isCollection()) {
			// a value a call could not send (#460)
			DatabaseCharset.requireHeld(encoded, scalarOf(target), argument.where(), connection);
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
			if (parameter.isCollection()) {
				// a package collection of an evolved type, which the driver cannot describe, sent nor read (#653)
				PackageCollections.requireDescribable(types.collectionType(parameter, routine.schema(), connection),
						parameter.name() + " of " + routine.qualifiedName(), false, connection, types.descriptions());
			}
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
			Argument value = routine.returnValue().get();
			if (value.isCollection()) {
				PackageCollections.requireDescribable(types.collectionType(value, routine.schema(), connection),
						"the return value of " + routine.qualifiedName(), false, connection, types.descriptions());
			}
			requireReadable(JavaTarget.ofReturn(method, types.converters()), value, routine, connection);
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
			java.lang.reflect.Type element = RoutineMetadata.elementOrValueTypeOf(generic);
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
		} else if (argument.isCollection()
				&& !(argument.isIndexBy() && java.util.Map.class.isAssignableFrom(target.type()))) {
			// an INDEX BY read with its keys is a Map, which validation checked (#227)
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
				binding.requireSendable(Session.of(connection).driver(), connection);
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
		// an INDEX BY VARCHAR2's go through a block, as numbers, whatever the driver (#227)
		boolean byText = collection.indexBy() != null && collection.indexBy().contains("CHAR");
		// a package's collections go through lists on 11.2, as numbers too (#452, #679)
		boolean listed = collection.inPackage() && !Session.of(connection).driver().bindsPackageTypes();
		if (collection.holdsBooleans() && !byText && !listed) {
			Session.of(connection).driver().requireBooleanElementsSent(parameter, collection.innermost().bindName());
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
				binding.requireSendable(Session.of(connection).driver(), connection);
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
		Session session = Session.of(connection);
		DriverProfile profile = session.driver();
		CallPlan plan = plans.of(method, routine, profile, p -> {
			Carriers carriers = Carriers.of(p).byText(byTextOf(routine, args.length, expectsResult, connection))
					.packageTypes(p.bindsPackageTypes() ? java.util.Map.of()
							: packageTypesOf(routine, args.length, expectsResult, connection));
			return CallPlan.of(method, routine, routine.statementLayout(args.length, expectsResult, carriers),
					types.converters(), carriers);
		});
		return run.run(plan, args, connection, session);
	}

	/**
	 * The carriers of {@code routine}'s {@code INDEX BY VARCHAR2} arguments, at their positions in the dictionary, a
	 * return value's 0, from each collection's description (#227): the routine was validated, so each holds a scalar
	 * that crosses.
	 */
	private java.util.Map<Integer, io.github.rponte.penitent.internal.driver.IndexByText> byTextOf(
			RoutineMetadata routine, int given, boolean expectsResult, Connection connection) {
		java.util.Map<Integer, io.github.rponte.penitent.internal.driver.IndexByText> carriers = new java.util.HashMap<>();
		List<Argument> arguments = new java.util.ArrayList<>(routine.parameters().subList(0, given));
		if (expectsResult) {
			routine.returnValue().ifPresent(arguments::add);
		}
		for (Argument argument : arguments) {
			if (!argument.isIndexBy()) {
				continue;
			}
			io.github.rponte.penitent.internal.convert.CollectionType collection = types.collectionType(argument,
					routine.schema(), connection);
			if (collection.indexBy() == null || !collection.indexBy().contains("CHAR")
					|| !Session.of(connection).driver().bindsPackageTypes()) {
				// on Oracle 11.2, through lists the driver binds, as any type a package declares (#679)
				continue;
			}
			io.github.rponte.penitent.internal.driver.IndexByText.Values values = collection.scalar() == null ? null
					: io.github.rponte.penitent.internal.driver.IndexByText.Values.of(collection.scalar());
			if (values == null) {
				throw new IllegalStateException("an INDEX BY VARCHAR2 of " + collection.elementTypeName()
						+ " passed validation: " + collection.bindName());
			}
			String what = (argument.isReturnValue() ? "the return value" : argument.name()) + " of "
					+ routine.qualifiedName() + " is INDEX BY " + collection.indexBy();
			carriers.put(argument.position(), new io.github.rponte.penitent.internal.driver.IndexByText(
					argument.collectionBindName(), values, what));
		}
		return carriers;
	}

	/**
	 * The carriers of {@code routine}'s arguments of types a package declares, at their positions in the dictionary, a
	 * return value's 0, where the driver binds no such type (#452): a RECORD and a {@code %ROWTYPE} sent and read field
	 * by field, a {@code TABLE OF} and a {@code VARRAY} through lists the driver binds; or refused, naming what they
	 * cannot carry.
	 */
	private java.util.Map<Integer, io.github.rponte.penitent.internal.driver.BlockCarrier> packageTypesOf(
			RoutineMetadata routine, int given, boolean expectsResult, Connection connection) {
		java.util.Map<Integer, io.github.rponte.penitent.internal.driver.BlockCarrier> carriers = new java.util.HashMap<>();
		List<Argument> arguments = new java.util.ArrayList<>(routine.parameters().subList(0, given));
		if (expectsResult) {
			routine.returnValue().ifPresent(arguments::add);
		}
		for (Argument argument : arguments) {
			if (argument.isStruct()) {
				io.github.rponte.penitent.internal.convert.CompositeType type = argument.compositeType(routine.schema());
				if (type == null
						|| type.kind() == io.github.rponte.penitent.internal.convert.CompositeType.Kind.OBJECT) {
					continue;
				}
				String what = (argument.isReturnValue() ? "the return value" : argument.name()) + " of "
						+ routine.qualifiedName();
				carriers.put(argument.position(), io.github.rponte.penitent.internal.binding.TypeBinding
						.recordCarrierOf(types.descriptions(), types.dictionary(connection), type, what));
			} else if (argument.isCollection()) {
				// an INDEX BY too, at its keys (#679)
				io.github.rponte.penitent.internal.convert.CollectionType collection = types.collectionType(argument,
						routine.schema(), connection);
				if (!collection.inPackage()) {
					continue;
				}
				String what = (argument.isReturnValue() ? "the return value" : argument.name()) + " of "
						+ routine.qualifiedName();
				carriers.put(argument.position(),
						io.github.rponte.penitent.internal.binding.TypeBinding.listsOf(types.descriptions(),
								types.dictionary(connection), collection, argument.collectionBindName(), what));
			}
		}
		return carriers;
	}

	/** The Oracle type of {@code argument}, as {@link TextConversions} decides by. */
	static OracleScalar scalarOf(Argument argument) {
		// a formal parameter's precision is not checked, as Oracle documents, but an INTERVAL's is (#199)
		boolean interval = argument.dataType().startsWith("INTERVAL");
		return new OracleScalar(argument.dataType(), argument.plsType(), interval ? argument.precision() : null,
				interval ? argument.scale() : null);
	}
}
