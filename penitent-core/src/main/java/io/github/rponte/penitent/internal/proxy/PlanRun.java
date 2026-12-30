package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Types;
import java.util.Collection;

import io.github.rponte.penitent.internal.binding.ArrayBinder;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.binding.PackageCollections;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.convert.DeclaredLength;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.OracleBoolean;
import io.github.rponte.penitent.internal.convert.OracleJson;
import io.github.rponte.penitent.internal.convert.SqlTypes;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineValidation;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * Runs a {@link CallPlan} on every call, a routine's and a block's alike (architecture decision 0003, steps 3 and 4):
 * registers the result, binds each value and registers each output, sends the statement, reads every output and the
 * result before setting any {@code PlsqlOut}, and tells the run's listener, deciding nothing the plan holds. What it
 * decides is what depends on the value: whether a text goes as a LOB, from its size, and whether it is null. Each slot
 * binds and reads by what it knows: a routine's by its description, a block's by the type it declares, resolved in
 * the session's schema, or its Java type (#550). {@link RoutineCall} and {@link BlockCall} compile the plan; the
 * former explains a failure.
 */
final class PlanRun {

	private final TypeCache types;
	private final ValueEncoder encoder;
	private final ValueDecoder decoder;

	PlanRun(TypeCache types, ValueEncoder encoder, ValueDecoder decoder) {
		this.types = types;
		this.encoder = encoder;
		this.decoder = decoder;
	}

	/** {@code plan} run with {@code args} on {@code connection}, one listener for the run, a {@link RunLog}. */
	Object run(CallPlan plan, Object[] args, Connection connection, Session session) {
		return run(plan, args, null, connection, session);
	}

	/**
	 * {@code plan} run with {@code args} on {@code connection}, one listener for the run, a {@link RunLog}; a block's
	 * declared types resolved by {@code sessionTypes}, which a routine's plan does not use.
	 */
	Object run(CallPlan plan, Object[] args, SessionTypes sessionTypes, Connection connection, Session session) {
		CallListener log = new RunLog();
		log.beforeRun(plan);
		try {
			Object result = call(plan, args, sessionTypes, connection, session, log);
			log.afterRun(plan);
			return result;
		} catch (RuntimeException e) {
			log.afterRunFailure(plan, e);
			throw e;
		}
	}

	private Object call(CallPlan plan, Object[] args, SessionTypes sessionTypes, Connection connection,
			Session session, CallListener log) {
		String sql = plan.source().sql();
		String name = plan.source().name();
		try (CallableStatement statement = connection.prepareCall(sql)) {

			if (plan.result() != null) {
				registerResult(statement, plan, sessionTypes, connection);
			}
			for (CallPlan.Slot slot : plan.slots()) {
				if (slot instanceof CallPlan.RoutineSlot argument) {
					bindArgument(statement, plan.routine().routine(), argument, args[argument.index()], sql, connection,
							session, log);
				} else {
					bindBlockValue(statement, plan, (CallPlan.BlockSlot) slot, args[slot.index()], sessionTypes,
							connection, session, log);
				}
			}

			log.beforeRoundTrip(plan);
			if (plan.source() instanceof CallPlan.Routine routine) {
				try {
					Jdbc.execute(statement, sql, name);
				} catch (SqlFailure e) {
					throw RefusedAtTheCall.explained(e, routine.routine(), args);
				}
			} else {
				Jdbc.execute(statement, sql, name);
			}
			log.afterRoundTrip(plan);
			try {
				// all read before any is set: a failure reading one leaves every PlsqlOut as it was
				Object[] outs = null;
				for (CallPlan.Slot slot : plan.slots()) {
					if (slot.output()) {
						if (outs == null) {
							outs = new Object[args.length];
						}
						outs[slot.index()] = read(statement, plan, slot, sessionTypes, connection, log);
					}
				}
				log.afterOuts(plan);
				Object result = plan.result() == null ? null
						: read(statement, plan, plan.result(), sessionTypes, connection, log);
				if (outs != null) {
					for (CallPlan.Slot slot : plan.slots()) {
						if (slot.output()) {
							PlsqlOutAccess.set((PlsqlOut<?>) args[slot.index()], outs[slot.index()]);
						}
					}
				}
				return result;
			} catch (SQLException e) {
				throw new SqlFailure(sql, e, PlsqlFailure.Phase.RESULT);
			} catch (DriverFailure e) {
				throw e.ofCall(name, sql, PlsqlFailure.Phase.RESULT);
			}
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.PREPARATION);
		} catch (DriverFailure e) {
			// preparing or closing the statement
			throw e.ofCall(name, sql, e.operation().endsWith(".close") ? PlsqlFailure.Phase.RESULT
					: PlsqlFailure.Phase.PREPARATION);
		}
	}

	/** The result registered as an output: a routine's return value, or a block's {@code :result}. */
	private void registerResult(CallableStatement statement, CallPlan plan, SessionTypes sessionTypes,
			Connection connection) throws SQLException {
		String sql = plan.source().sql();
		if (plan.result() instanceof CallPlan.RoutineSlot returned) {
			RoutineMetadata routine = plan.routine().routine();
			try {
				registerOut(statement, returned.positions().out(), returned.argument(), returned.type(),
						returned.carrier(), routine.schema(), connection);
			} catch (DriverFailure e) {
				throw bindingFailure(e, "the return value of " + routine.qualifiedName(), sql);
			} catch (SQLException e) {
				// a package collection of a type evolved after the call's types were checked (#653)
				throw PackageCollections.explained(e, "the return value of " + routine.qualifiedName());
			}
		} else {
			CallPlan.BlockSlot returned = (CallPlan.BlockSlot) plan.result();
			requirePlsqlBooleanBound(returned, ":" + returned.name(), Session.of(connection));
			requirePackageTypeBound(returned, ":" + returned.name(), sessionTypes, Session.of(connection));
			try {
				registerBlockResult(statement, returned, plan.method(), sessionTypes);
			} catch (DriverFailure e) {
				throw bindingFailure(e, returned, plan, sql);
			} catch (SQLException e) {
				throw PackageCollections.explained(e, ":" + returned.name());
			}
		}
	}

	/**
	 * Refuses a block's native PL/SQL {@code BOOLEAN}, {@code what} naming it, on a database that binds none, Oracle
	 * 11.2, as the call begins (#452); a cursor, a declared type and a flag sent by its literals are no {@code BOOLEAN}
	 * bound.
	 */
	private static void requirePlsqlBooleanBound(CallPlan.BlockSlot slot, String what, Session session) {
		if (!slot.cursor() && slot.declaredType() == null && slot.type() != null
				&& slot.type().sqlType() == Jdbc.ORACLE_PLSQL_BOOLEAN) {
			session.driver().requirePlsqlBooleanBound(what);
		}
	}

	/**
	 * Refuses a block's RECORD or {@code %ROWTYPE}, {@code what} naming it, where the driver binds no type a package
	 * declares, Oracle 11.2, as the call begins (#452). A routine's goes field by field, through a variable the library
	 * declares around the call; a block's PL/SQL is the application's, which the library never rewrites.
	 */
	private static void requirePackageTypeBound(CallPlan.BlockSlot slot, String what, SessionTypes sessionTypes,
			Session session) {
		if (slot.cursor() || slot.declaredType() == null || session.driver().bindsPackageTypes()) {
			return;
		}
		BlockMetadata.DeclaredType declared = sessionTypes.of(slot.declaredType());
		io.github.rponte.penitent.internal.convert.CompositeType composite = declared.composite();
		io.github.rponte.penitent.internal.convert.CollectionType collection = declared.collection();
		// an INDEX BY too, which only a package declares (#679)
		if (collection != null && collection.inPackage()) {
			throw new PlsqlMappingException(what + " is a " + collection.bindName().replace("\"", "") + ", a"
					+ " collection a package declares, which Oracle binds from 12c on, and this database is Oracle "
					+ session.driver().database() + ": declare it with a type of the schema, CREATE TYPE ... AS TABLE"
					+ " OF, which the driver binds; or call a routine that takes it, which Penitent sends through lists"
					+ " the driver binds");
		}
		if (composite == null || composite.kind() == io.github.rponte.penitent.internal.convert.CompositeType.Kind.OBJECT) {
			return;
		}
		throw new PlsqlMappingException(what + " is a " + composite.qualifiedBindName().replace("\"", "") + ", a type"
				+ " a package or a table declares, which Oracle binds from 12c on, and this database is Oracle "
				+ session.driver().database() + ": send its fields as parameters of their own, and make the record in"
				+ " the block; or call a routine that takes it, which Penitent sends field by field");
	}

	/** A routine's argument bound, its output registered, or both for an {@code IN OUT}. */
	private void bindArgument(CallableStatement statement, RoutineMetadata routine, CallPlan.RoutineSlot argument,
			Object arg, String sql, Connection connection, Session session, CallListener log) throws SQLException {
		Argument parameter = argument.argument();
		StatementLayout.Positions slot = argument.positions();
		PlsqlBoolean literals = argument.literals();
		try {
			if (parameter.isOut()) {
				if (arg == null) {
					throw new PlsqlMappingException(parameter.name() + " of " + routine.qualifiedName()
							+ " is " + parameter.inOut() + "; pass a PlsqlOut, not null");
				}
				// from 32,767 bytes the driver sends the value as a LOB, and the output must match (#215)
				int lobSqlType = SqlTypes.NONE;
				if (parameter.isIn()) {
					Object bound = bindValue(statement, slot.in(), toDatabase(((PlsqlOut<?>) arg).get(), argument,
							routine), argument, literals, routine, connection, session, log);
					lobSqlType = argument.type().sentAsLobSqlType(bound, session);
				}
				if (lobSqlType != SqlTypes.NONE) {
					statement.registerOutParameter(slot.out(), lobSqlType);
				} else {
					registerOut(statement, slot.out(), parameter, argument.type(), argument.carrier(), routine.schema(),
							connection);
				}
			} else {
				bindValue(statement, slot.in(), toDatabase(arg, argument, routine), argument, literals, routine,
						connection, session, log);
			}
		} catch (DriverFailure e) {
			throw bindingFailure(e, parameter.name() + " of " + routine.qualifiedName(), sql);
		} catch (SQLException e) {
			// a package collection of a type evolved after the call's types were checked (#653)
			throw PackageCollections.explained(e, parameter.name() + " of " + routine.qualifiedName());
		}
	}

	/** A block's value bound, its output registered, or both for a {@code PlsqlOut} that holds a value. */
	private void bindBlockValue(CallableStatement statement, CallPlan plan, CallPlan.BlockSlot slot, Object arg,
			SessionTypes sessionTypes, Connection connection, Session session, CallListener log) throws SQLException {
		requirePlsqlBooleanBound(slot, "parameter " + slot.name(), session);
		requirePackageTypeBound(slot, "parameter " + slot.name(), sessionTypes, session);
		try {
			if (slot.output()) {
				bindOutput(statement, slot, (PlsqlOut<?>) arg, plan.method(), sessionTypes, connection, session, log);
			} else {
				bindParameter(statement, slot, arg, sessionTypes, connection, session, log);
			}
		} catch (DriverFailure e) {
			throw bindingFailure(e, slot, plan, plan.source().sql());
		} catch (SQLException e) {
			throw PackageCollections.explained(e, ":" + slot.name());
		}
	}

	/**
	 * An output, or the result, read back: a routine's by its description, which tells the listener; a block's by its
	 * slot, told here.
	 */
	private Object read(CallableStatement statement, CallPlan plan, CallPlan.Slot slot, SessionTypes sessionTypes,
			Connection connection, CallListener log) throws SQLException {
		if (slot instanceof CallPlan.RoutineSlot argument) {
			RoutineMetadata routine = plan.routine().routine();
			boolean result = argument.index() == CallPlan.Slot.RESULT;
			try {
				return decoder.decodeValue(statement, argument.positions().out(), argument.argument(), argument.out(),
						routine, connection, log, argument);
			} catch (ScalarCodec.ConversionException e) {
				throw new PlsqlMappingException((result ? "the return value" : argument.argument().name()) + " of "
						+ routine.qualifiedName() + ": " + e.getMessage(), e);
			}
		}
		CallPlan.BlockSlot value = (CallPlan.BlockSlot) slot;
		Object read;
		try {
			read = decodeOutput(statement, value.position(), value.out(), value.cursor(), value.declaredType(),
					value.type(), value.index() != CallPlan.Slot.RESULT, value.flag(), value.arrays(), sessionTypes,
					connection);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(e.getMessage(), e);
		}
		if (value.index() == CallPlan.Slot.RESULT) {
			log.resultRead(read);
		} else {
			log.outRead(value, read);
		}
		return read;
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
	 * A JSON value goes as its text, which its type writes (#594).
	 */
	static Object toDatabase(Object value, CallPlan.RoutineSlot argument, RoutineMetadata routine) {
		Argument parameter = argument.argument();
		Object converted = textOfDocument(converted(argument.converter(), value, parameter.name(), routine));
		// a scalar is sent to its type, converted in Java or refused whatever the session (#199), by bindable or
		// writable (#608)
		return converted;
	}

	/**
	 * A {@code PlsqlJson} as its text, checked when it was made, which a {@code JSON} argument takes as a text is, and a
	 * {@code VARCHAR2} or a {@code CLOB} as it is (#136); anything else as it is.
	 */
	static Object textOfDocument(Object value) {
		return value instanceof io.github.rponte.penitent.json.PlsqlJson json ? json.text() : value;
	}

	/** {@code value} through {@code applied}, element by element where it applies to the elements of a list. */
	static Object converted(AppliedConverter applied, Object value, String what, RoutineMetadata routine) {
		if (applied == null) {
			return value;
		}
		try {
			if (!applied.elementWise()) {
				return applied.toDatabase(value);
			}
			if (value instanceof java.util.Map<?, ?> map) {
				// an INDEX BY's values, sent with their keys (#227)
				java.util.Map<Object, Object> converted = new java.util.LinkedHashMap<>();
				map.forEach((key, element) -> converted.put(key, applied.toDatabase(element)));
				return converted;
			}
			return value == null ? null
					: java.util.Arrays.stream(ValueEncoder.toArray(value)).map(applied::toDatabase).toList().toArray();
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(what + " of " + routine.qualifiedName() + ": " + e.getMessage(), e);
		}
	}


	private static void registerOut(CallableStatement statement, int position, Argument argument, OracleType type,
			Carrier carrier, String schema, Connection connection) throws SQLException {
		if (carrier != null) {
			carrier.registerOut(statement, position);
		} else if (argument.isStruct() || argument.isCollection()) {
			statement.registerOutParameter(position, Jdbc.sqlTypeOf(argument),
					bindTypeNameOf(argument, schema, connection));
		} else {
			// the form with a type name is for named types: with an empty name, a RAW yields ORA-17012
			statement.registerOutParameter(position, sqlTypeOf(type, argument));
		}
	}

	/** {@code type}'s JDBC type, kept with it (#588); none fails as a bug of Penitent's, as {@code Jdbc} does. */
	private static int sqlTypeOf(OracleType type, Argument argument) {
		int sqlType = type.sqlType();
		if (sqlType == SqlTypes.NONE) {
			throw Jdbc.noJdbcType(argument);
		}
		return sqlType;
	}

	/**
	 * Whether {@code argument} is an {@code INDEX BY VARCHAR2} a carrier sends, by its keys and values (#227), or
	 * through lists on Oracle 11.2 (#679).
	 */
	private static boolean textKeyed(CallPlan.RoutineSlot argument) {
		return argument.carrier() instanceof io.github.rponte.penitent.internal.driver.IndexByText
				|| argument.carrier() instanceof io.github.rponte.penitent.internal.driver.CollectionLists lists
						&& lists.keyedByText();
	}

	/** Binds {@code value} to {@code parameter}, and returns it as bound. */
	private Object bindValue(CallableStatement statement, int position, Object value, CallPlan.RoutineSlot argument,
			PlsqlBoolean literals, RoutineMetadata routine, Connection connection, Session session, CallListener log)
			throws SQLException {
		Argument parameter = argument.argument();
		String schema = routine.schema();
		if (parameter.isIndexBy()) {
			// sent at its keys, a Map's, or a List's from 1, which the driver takes from a Map (#227, #643); null as an
			// empty one, which is what NULL is for an INDEX BY in PL/SQL
			value = value == null ? java.util.Map.of() : value;
			// an INDEX BY VARCHAR2's keys, Strings, are checked as they are written (#227)
			if (value instanceof java.util.Map<?, ?> map && !textKeyed(argument)) {
				ValueEncoder.requireIntegerKeys(map, parameter.name() + " of " + routine.qualifiedName());
			}
		}
		// a scalar's value checked and encoded by its type (#592); NULL, a composite and a collection by the encoder
		Object bindable;
		try {
			bindable = value == null || parameter.isStruct() || parameter.isCollection()
				? encoder.encode(value, parameter, literals, schema, connection, session)
				: argument.type().bindable(value, argument.flag(), (Where.Parameter) argument.where(), session,
						connection);
		} catch (ScalarCodec.ConversionException e) {
			// an INDEX BY VARCHAR2's key or value, said with the argument it is (#227)
			if (textKeyed(argument)) {
				throw new PlsqlMappingException(parameter.name() + " of " + routine.qualifiedName() + ": "
						+ e.getMessage(), e);
			}
			throw e;
		}
		log.bound(argument, bindable);
		Carrier carrier = argument.carrier();
		if (bindable == null) {
			bindNull(statement, position, parameter, argument.type(), carrier, schema, connection);
		} else if (carrier != null) {
			carrier.bind(statement, position, bindable);
		} else {
			// by its type: a BOOLEAN's code, a BINARY_*'s setter, a national text's, an IN OUT's local time zone
			// (#510), JSON's type, as plain text PLS-00306 (#594), or as the parameter's type, which an IN OUT is
			// registered with (#204, #588)
			argument.type().bind(statement, position, bindable, parameter.isOut(), (Where.Parameter) argument.where(),
					connection);
		}
		return bindable;
	}

	/**
	 * A null needs its type: that is what Oracle uses to resolve the version of an overloaded
	 * routine, and without the name a composite or a collection yields {@code PLS-00306}.
	 */
	private static void bindNull(CallableStatement statement, int position, Argument target, OracleType type,
			Carrier carrier, String schema, Connection connection) throws SQLException {
		if (carrier != null) {
			carrier.bindNull(statement, position);
		} else if (target.isStruct() || target.isCollection()) {
			statement.setNull(position, Jdbc.sqlTypeOf(target), bindTypeNameOf(target, schema, connection));
		} else {
			statement.setNull(position, sqlTypeOf(type, target));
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

	/** A block's value failing to bind: the method, which the message starts with, names the block; otherwise the block. */
	private static RuntimeException bindingFailure(DriverFailure e, CallPlan.BlockSlot slot, CallPlan plan,
			String sql) {
		return e.inBinding() ? e.ofBinding(":" + slot.name())
				: e.ofCall(":" + slot.name() + " of " + plan.source().name(), sql, PlsqlFailure.Phase.PREPARATION);
	}

	/**
	 * A cursor needs no name; a collection or a composite needs the one in {@code resultType}; a
	 * scalar takes its SQL type from Java. Whatever does not fit fails here, before the block runs.
	 */
	private static void registerBlockResult(CallableStatement statement, CallPlan.BlockSlot result, Method method,
			SessionTypes sessionTypes) throws SQLException {
		int position = result.position();
		if (result.cursor()) {
			statement.registerOutParameter(position, Types.REF_CURSOR);
			return;
		}
		if (result.declaredType() == null) {
			// by its type, the one its Java type maps to (#601)
			int sqlType = result.type().sqlType();
			if (sqlType == Jdbc.ORACLE_JSON) {
				SessionTypes.requireJsonType(statement.getConnection(), ":result", "declare a String, and assign the"
						+ " JSON text to :result, as in :result := o.to_clob");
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
		// what it is read into was checked as the block was compiled, with the types it names: see BlockCall
		BlockMetadata.DeclaredType declared = sessionTypes.of(result.declaredType());
		statement.registerOutParameter(position, declared.isCollection() ? Types.ARRAY : Types.STRUCT,
				SessionTypes.bindNameOf(declared, sessionTypes.connection()));
	}

	/**
	 * As with :result: without a dictionary, a Java boolean is a PL/SQL BOOLEAN, unless
	 * {@link PlsqlBoolean} declares the literals. A composite or a collection has to say its Oracle
	 * type with {@link PlsqlType}: the block has no signature to take it from.
	 */
	private void bindParameter(CallableStatement statement, CallPlan.BlockSlot slot, Object declaredValue,
			SessionTypes sessionTypes, Connection connection, Session session, CallListener log) throws SQLException {
		int position = slot.position();
		String name = slot.name();
		PlsqlBoolean literals = slot.literals();
		AppliedConverter applied = slot.converter();
		Object value = applied == null ? declaredValue : applied.toDatabase(declaredValue);
		// what it is sent as, and the type it declares, were checked as the plan was compiled: see requireCarried
		Class<?> javaType = slot.sent();
		String typeName = slot.declaredType();
		if (typeName != null) {
			bindDeclared(statement, slot, value, sessionTypes.of(typeName), slot.carried(),
					slot.carriedGeneric(), literals, connection, session, log);
			return;
		}
		// a JSON by its type's bind, which takes the driver's refusals of its text as a routine's (#600); a native BOOLEAN
		// with its type's SQL code, as before (#601)
		OracleType type = slot.type();
		if (slot.scalar() != null && !(type instanceof OracleJson) && !(type instanceof OracleBoolean)) {
			bindDeclaredScalar(statement, slot, value, type, connection, session, log);
			return;
		}
		if (type instanceof OracleJson) {
			SessionTypes.requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it in the"
					+ " block, as in json_object_t(:" + name + ")");
			log.bound(slot, value);
			if (value == null) {
				statement.setNull(position, type.sqlType());
			} else {
				// checked when it was made; the driver parses it into OSON, Oracle's binary form, before sending it
				type.bind(statement, position, ((PlsqlJson) value).text(), slot.output(), new Where.BlockParameter(name),
						connection);
			}
		} else if (type instanceof OracleBoolean) {
			log.bound(slot, value);
			statement.setObject(position, value, type.sqlType());
		} else {
			Object bindable;
			try {
				bindable = ScalarCodec.encode(value, slot.flag());
			} catch (ScalarCodec.ConversionException e) {
				// such as a date beyond Oracle's range, named as the block's other refusals are
				throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage(), e);
			}
			log.bound(slot, bindable);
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
					// a block declares the type of its scalar with @PlsqlType (#602)
					throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage()
							+ (bindable instanceof Double || bindable instanceof Float
									? "; in a block, as @PlsqlType(\"BINARY_DOUBLE\") on the parameter" : ""), e);
				}
				// a text goes in the database's character set, which may not hold all of it (#460)
				DatabaseCharset.requireHeld(bindable, null, new Where.BlockParameter(name), session);
				statement.setObject(position, ScalarCodec.forDriver(bindable));
			}
		}
	}

	/**
	 * A scalar the block declares the Oracle type of (#602): checked and bound as a routine's parameter of that type
	 * is, PL/SQL's 32,767 bytes, a fraction into an integer, a national text, and, as an attribute of that type, its
	 * declared length, a text's or a {@code RAW}'s; {@code NULL} with its type's SQL code.
	 */
	private static void bindDeclaredScalar(CallableStatement statement, CallPlan.BlockSlot slot, Object value,
			OracleType type, Connection connection, Session session, CallListener log) throws SQLException {
		Object bindable;
		try {
			bindable = type.bindable(value, slot.flag(), slot.where(), session, connection);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(slot.where().shown() + ": " + e.getMessage(), e);
		}
		DeclaredLength.requireWithin(bindable, slot.scalar(), slot.where(), session);
		log.bound(slot, bindable);
		if (bindable == null) {
			statement.setNull(slot.position(), type.sqlType());
		} else {
			type.bind(statement, slot.position(), bindable, slot.output(), slot.where(), connection);
		}
	}

	/** A null still needs the type's name: without it, Oracle does not know what the block receives. */
	private void bindDeclared(CallableStatement statement, CallPlan.BlockSlot slot, Object value,
			BlockMetadata.DeclaredType type, Class<?> javaType, java.lang.reflect.Type generic, PlsqlBoolean literals,
			Connection connection, Session session, CallListener log) throws SQLException {
		int position = slot.position();
		String name = slot.name();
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
				types.requireNullable(type.composite(), new Where.BlockParameter(name), connection);
			}
			log.bound(slot, null);
			statement.setNull(position, sqlType, SessionTypes.bindNameOf(type, connection));
			return;
		}
		Object bindable = type.isCollection()
				? encoder.encodeCollection(value, type.collection(), literals, connection, session)
				: types.binding(value.getClass(), type.composite(), connection).toStruct(value, connection, session);
		log.bound(slot, bindable);
		statement.setObject(position, bindable);
	}

	/**
	 * An output read back, {@code :result} or a {@code PlsqlOut}: a cursor or a collection as for a routine, a
	 * composite by the type the block names, and a scalar by its Java type.
	 */
	private Object decodeOutput(CallableStatement statement, int position, JavaTarget target, boolean cursor,
			String typeName, OracleType type, boolean out, BooleanStrategy flag, ArrayBinder.Held arrays,
			SessionTypes sessionTypes, Connection connection) throws SQLException {
		if (cursor) {
			return decoder.decodeCursor((java.sql.ResultSet) statement.getObject(position), target, "the block",
					connection);
		}
		if (typeName == null || typeName.isBlank()) {
			// a scalar's converter, which compiling the block checked: see BlockCall.scalarInBlock
			AppliedConverter applied = target.converter();
			Class<?> read = applied == null ? target.type() : applied.databaseType();
			// read and received by its type, the one its Java type maps to (#601): JSON by its text, a BOOLEAN's NULL
			Object raw = type.read(statement, position, read, out);
			return applied == null
					// a flag by the block's strategy, resolved as it was compiled (#457)
					? type.received(raw, target.type(), flag, connection)
					: applied.fromDatabase(type.received(raw, applied.databaseType(), flag, connection));
		}
		Object raw = statement.getObject(position);
		BlockMetadata.DeclaredType declared = sessionTypes.of(typeName);
		if (declared.isCollection()) {
			if (raw == null) {
				// NULL, as a routine's return value reads it (#213)
				return null;
			}
			java.lang.reflect.Type element = ValueDecoder.elementGenericOf(target);
			// read by the binder kept in the slot, made again for another session's collection (#624)
			return decoder.readerOf(arrays, declared.collection(), element, null, target.literals())
					.read(OracleArrays.elements((Array) raw, ValueDecoder.classOf(element)), connection);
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
			SessionTypes sessionTypes, Connection connection, Session session, CallListener log) throws SQLException {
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
				requireSendable(name, type, slot.carriedGeneric(), sessionTypes, connection);
				bindDeclared(statement, slot, applied == null ? value : applied.toDatabase(value), type,
						slot.carried(), slot.carriedGeneric(), literals, connection, session, log);
			}
			statement.registerOutParameter(position, type.isCollection() ? Types.ARRAY : Types.STRUCT,
					SessionTypes.bindNameOf(type, connection));
			return;
		}
		if (value != null) {
			bindParameter(statement, slot, value, sessionTypes, connection, session, log);
		}
		// by its type, the one its Java type maps to (#601)
		int sqlType = slot.type().sqlType();
		if (sqlType == Jdbc.ORACLE_JSON) {
			SessionTypes.requireJsonType(connection, "parameter " + name, "declare a String, and assign the JSON text to :"
					+ name);
		} else if (sqlType == Jdbc.ORACLE_PLSQL_BOOLEAN) {
			// some versions read a null BOOLEAN wrong: see NullBooleanOutputs
			NullBooleanOutputs.warnIfMisread(method, CallLog.javaName(method) + " reads a BOOLEAN into parameter " + name,
					connection);
		}
		statement.registerOutParameter(position, sqlType, "");
	}

	/** What an {@code IN OUT} sends is checked as an {@code IN} parameter's is, before the call. */
	private static void requireSendable(String name, BlockMetadata.DeclaredType type, java.lang.reflect.Type generic,
			SessionTypes sessionTypes, Connection connection) {
		if (type.isIndexBy()) {
			throw new PlsqlMappingException("parameter " + name + ": " + type.collection().bindName().replace("\"", "")
					+ " is INDEX BY, and the driver would write it starting at index 0, not 1; pass an empty PlsqlOut,"
					+ " which only reads it, or declare a TABLE OF collection");
		}
		sessionTypes.requireSendable(name, type, generic);
	}
}
