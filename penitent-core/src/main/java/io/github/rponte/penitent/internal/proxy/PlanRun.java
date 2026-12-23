package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Types;
import java.util.Collection;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
import io.github.rponte.penitent.internal.convert.TextConversions;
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
	Object run(CallPlan plan, Object[] args, Connection connection) {
		return run(plan, args, null, connection);
	}

	/**
	 * {@code plan} run with {@code args} on {@code connection}, one listener for the run, a {@link RunLog}; a block's
	 * declared types resolved by {@code sessionTypes}, which a routine's plan does not use.
	 */
	Object run(CallPlan plan, Object[] args, SessionTypes sessionTypes, Connection connection) {
		CallListener log = new RunLog();
		log.beforeRun(plan);
		try {
			Object result = call(plan, args, sessionTypes, connection, log);
			log.afterRun(plan);
			return result;
		} catch (RuntimeException e) {
			log.afterRunFailure(plan, e);
			throw e;
		}
	}

	private Object call(CallPlan plan, Object[] args, SessionTypes sessionTypes, Connection connection,
			CallListener log) {
		String sql = plan.source().sql();
		String name = plan.source().name();
		try (CallableStatement statement = connection.prepareCall(sql)) {

			if (plan.result() != null) {
				registerResult(statement, plan, sessionTypes, connection);
			}
			for (CallPlan.Slot slot : plan.slots()) {
				if (slot instanceof CallPlan.RoutineSlot argument) {
					bindArgument(statement, plan.routine().routine(), argument, args[argument.index()], sql, connection,
							log);
				} else {
					bindBlockValue(statement, plan, (CallPlan.BlockSlot) slot, args[slot.index()], sessionTypes,
							connection, log);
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
				registerOut(statement, returned.positions().out(), returned.argument(), returned.carrier(),
						routine.schema(), connection);
			} catch (DriverFailure e) {
				throw bindingFailure(e, "the return value of " + routine.qualifiedName(), sql);
			}
		} else {
			CallPlan.BlockSlot returned = (CallPlan.BlockSlot) plan.result();
			try {
				registerBlockResult(statement, returned, plan.method(), sessionTypes);
			} catch (DriverFailure e) {
				throw bindingFailure(e, returned, plan, sql);
			}
		}
	}

	/** A routine's argument bound, its output registered, or both for an {@code IN OUT}. */
	private void bindArgument(CallableStatement statement, RoutineMetadata routine, CallPlan.RoutineSlot argument,
			Object arg, String sql, Connection connection, CallListener log) throws SQLException {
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
				boolean sentAsLob = false;
				if (parameter.isIn()) {
					Object bound = bindValue(statement, slot.in(), toDatabase(((PlsqlOut<?>) arg).get(), argument,
							routine), argument, literals, routine, connection, log);
					sentAsLob = PlsqlSizes.sentAsLob(bound, parameter, connection);
				}
				if (sentAsLob) {
					statement.registerOutParameter(slot.out(), parameter.dataType().endsWith("RAW") ? Types.BLOB
							: Types.CLOB);
				} else {
					registerOut(statement, slot.out(), parameter, argument.carrier(), routine.schema(), connection);
				}
			} else {
				bindValue(statement, slot.in(), toDatabase(arg, argument, routine), argument, literals, routine,
						connection, log);
			}
		} catch (DriverFailure e) {
			throw bindingFailure(e, parameter.name() + " of " + routine.qualifiedName(), sql);
		}
	}

	/** A block's value bound, its output registered, or both for a {@code PlsqlOut} that holds a value. */
	private void bindBlockValue(CallableStatement statement, CallPlan plan, CallPlan.BlockSlot slot, Object arg,
			SessionTypes sessionTypes, Connection connection, CallListener log) throws SQLException {
		try {
			if (slot.output()) {
				bindOutput(statement, slot, (PlsqlOut<?>) arg, plan.method(), sessionTypes, connection, log);
			} else {
				bindParameter(statement, slot, arg, sessionTypes, connection, log);
			}
		} catch (DriverFailure e) {
			throw bindingFailure(e, slot, plan, plan.source().sql());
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
					value.flag(), sessionTypes, connection);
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
	 * A JSON value goes as its text, which {@link JsonCodec#text} writes from a {@code Map}, a {@code List} or a scalar.
	 */
	static Object toDatabase(Object value, CallPlan.RoutineSlot argument, RoutineMetadata routine) {
		Argument parameter = argument.argument();
		Object converted = textOfDocument(converted(argument.converter(), value, parameter.name(), routine));
		if (!parameter.isJson()) {
			// a scalar of another kind than its target's, converted in Java or refused, whatever the session (#199)
			return parameter.isStruct() || parameter.isCollection() ? converted
					: TextConversions.toSend(converted, argument.scalar(),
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
			return value == null ? null
					: java.util.Arrays.stream(ValueEncoder.toArray(value)).map(applied::toDatabase).toList().toArray();
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(what + " of " + routine.qualifiedName() + ": " + e.getMessage(), e);
		}
	}


	private static void registerOut(CallableStatement statement, int position, Argument argument, Carrier carrier,
			String schema, Connection connection) throws SQLException {
		if (carrier != null) {
			carrier.registerOut(statement, position);
		} else if (argument.isStruct() || argument.isCollection()) {
			statement.registerOutParameter(position, Jdbc.sqlTypeOf(argument),
					bindTypeNameOf(argument, schema, connection));
		} else {
			// the form with a type name is for named types: with an empty name, a RAW yields ORA-17012
			statement.registerOutParameter(position, Jdbc.sqlTypeOf(argument));
		}
	}

	/** Binds {@code value} to {@code parameter}, and returns it as bound. */
	private Object bindValue(CallableStatement statement, int position, Object value, CallPlan.RoutineSlot argument,
			PlsqlBoolean literals, RoutineMetadata routine, Connection connection, CallListener log)
			throws SQLException {
		Argument parameter = argument.argument();
		String schema = routine.schema();
		Object bindable = encoder.encode(value, parameter, literals, argument.flag(), schema, connection);
		// what PL/SQL cannot hold, before the call (#215)
		PlsqlSizes.requireWithin(bindable, parameter, routine.qualifiedName(), connection);
		// a character the database's character set has not, which Oracle would replace, silently (#460)
		// a CLOB's text is checked as it goes in the temporary LOB, which the encoder made of it
		DatabaseCharset.requireHeld(bindable instanceof java.sql.Clob && !(bindable instanceof java.sql.NClob)
				? ScalarCodec.encode(value, ScalarCodec.ValueConversion.DEFAULT) : bindable, argument.scalar(),
				parameter.name() + " of " + routine.qualifiedName(), connection);
		log.bound(argument, bindable);
		Carrier carrier = argument.carrier();
		if (bindable == null) {
			bindNull(statement, position, parameter, carrier, schema, connection);
		} else if (carrier != null) {
			carrier.bind(statement, position, bindable);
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
	private static void bindNull(CallableStatement statement, int position, Argument target, Carrier carrier,
			String schema, Connection connection) throws SQLException {
		if (carrier != null) {
			carrier.bindNull(statement, position);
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
			int sqlType = result.sqlType();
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
			bindDeclared(statement, slot, value, sessionTypes.of(typeName), slot.carried(),
					slot.carriedGeneric(), literals, connection, log);
			return;
		}
		if (javaType == PlsqlJson.class) {
			SessionTypes.requireJsonType(connection, "parameter " + name, "declare a String, with the JSON text, and convert it in the"
					+ " block, as in json_object_t(:" + name + ")");
			log.bound(slot, value);
			if (value == null) {
				statement.setNull(position, Jdbc.ORACLE_JSON);
			} else {
				// checked when it was made; the driver parses it into OSON, Oracle's binary form, before sending it
				statement.setObject(position, ((PlsqlJson) value).text(), Jdbc.ORACLE_JSON);
			}
		} else if (slot.flag() instanceof BooleanStrategy.NativeBoolean
				&& (javaType == boolean.class || javaType == Boolean.class)) {
			log.bound(slot, value);
			statement.setObject(position, value, Jdbc.ORACLE_PLSQL_BOOLEAN);
		} else {
			Object bindable;
			try {
				bindable = ScalarCodec.encode(value, ValueConversion.of(slot.flag()));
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
					throw new PlsqlMappingException("parameter " + name + ": " + e.getMessage(), e);
				}
				// a text goes in the database's character set, which may not hold all of it (#460)
				DatabaseCharset.requireHeld(bindable, null, "parameter " + name, connection);
				statement.setObject(position, ScalarCodec.forDriver(bindable));
			}
		}
	}

	/** A null still needs the type's name: without it, Oracle does not know what the block receives. */
	private void bindDeclared(CallableStatement statement, CallPlan.BlockSlot slot, Object value,
			BlockMetadata.DeclaredType type, Class<?> javaType, java.lang.reflect.Type generic, PlsqlBoolean literals,
			Connection connection, CallListener log) throws SQLException {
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
				types.requireNullable(type.composite(), "parameter " + name, connection);
			}
			log.bound(slot, null);
			statement.setNull(position, sqlType, SessionTypes.bindNameOf(type, connection));
			return;
		}
		Object bindable = type.isCollection()
				? encoder.encodeCollection(value, type.collection(), literals, connection)
				: types.binding(value.getClass(), type.composite(), connection).toStruct(value, connection);
		log.bound(slot, bindable);
		statement.setObject(position, bindable);
	}

	/**
	 * An output read back, {@code :result} or a {@code PlsqlOut}: a cursor or a collection as for a routine, a
	 * composite by the type the block names, and a scalar by its Java type.
	 */
	private Object decodeOutput(CallableStatement statement, int position, JavaTarget target, boolean cursor,
			String typeName, BooleanStrategy flag, SessionTypes sessionTypes, Connection connection)
			throws SQLException {
		if (cursor) {
			return decoder.decodeCursor((java.sql.ResultSet) statement.getObject(position), target, "the block",
					connection);
		}
		if (typeName == null || typeName.isBlank()) {
			// a scalar's converter, which compiling the block checked: see BlockCall.scalarInBlock
			AppliedConverter applied = target.converter();
			Class<?> read = applied == null ? target.type() : applied.databaseType();
			// Oracle's JSON type by its text: getObject would need a connection property
			Object raw = read == PlsqlJson.class
					? JsonCodec.read(statement.getString(position), PlsqlJson.class)
					: ScalarCodec.read(statement, position, read);
			return applied == null
					// a flag by the block's strategy, resolved as it was compiled (#457)
					? ScalarCodec.decode(raw, target.type(), ValueConversion.of(flag), connection)
					: applied.fromDatabase(ScalarCodec.decode(raw, applied.databaseType(), target.conversion(),
							connection));
		}
		Object raw = statement.getObject(position);
		BlockMetadata.DeclaredType declared = sessionTypes.of(typeName);
		if (declared.isCollection()) {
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
				requireSendable(name, type, slot.carriedGeneric(), sessionTypes, connection);
				bindDeclared(statement, slot, applied == null ? value : applied.toDatabase(value), type,
						slot.carried(), slot.carriedGeneric(), literals, connection, log);
			}
			statement.registerOutParameter(position, type.isCollection() ? Types.ARRAY : Types.STRUCT,
					SessionTypes.bindNameOf(type, connection));
			return;
		}
		if (value != null) {
			bindParameter(statement, slot, value, sessionTypes, connection, log);
		}
		int sqlType = slot.sqlType();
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
		DriverProfile driver = DriverProfile.of(connection);
		String refusal = type.collection() != null && type.collection().holdsBooleans()
				? driver.booleanElementsRefusal(type.collection().innermost().bindName())
				: null;
		if (refusal != null) {
			throw new PlsqlMappingException("parameter " + name + ": " + refusal);
		}
		sessionTypes.bindingsOf(type, generic).forEach(binding -> binding.requireSendable(driver, connection));
	}
}
