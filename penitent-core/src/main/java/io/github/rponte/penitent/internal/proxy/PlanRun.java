package io.github.rponte.penitent.internal.proxy;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.binding.TypeNameIntegration;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.log.CallListener;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * Runs a routine's {@link CallPlan} on every call (architecture decision 0003, step 3): binds each argument, registers
 * each output, sends the statement, reads the outputs and the return value, and tells the run's listener, deciding
 * nothing the plan holds. What it decides is what depends on the value: whether a text goes as a LOB, from its size,
 * and whether it is null. {@link RoutineCall} compiles the plan, and explains a failure.
 */
final class PlanRun {

	private final ValueEncoder encoder;
	private final ValueDecoder decoder;

	PlanRun(ValueEncoder encoder, ValueDecoder decoder) {
		this.encoder = encoder;
		this.decoder = decoder;
	}

	/** {@code plan} run with {@code args} on {@code connection}, one listener for the run, a {@link CallLog}. */
	Object run(CallPlan plan, Object[] args, Connection connection) {
		CallPlan.Routine source = plan.routine();
		RoutineMetadata routine = source.routine();
		CallListener log = CallLog.routine(routine.qualifiedName(), plan.method(), source.layout().statement());
		log.beforeRun();
		try {
			Object result = call(routine, args, connection, plan, log);
			log.afterRun();
			return result;
		} catch (RuntimeException e) {
			log.afterRunFailure(e);
			throw e;
		}
	}

	private Object call(RoutineMetadata routine, Object[] args, Connection connection, CallPlan plan,
			CallListener log) {
		boolean expectsResult = plan.result() != null;
		StatementLayout layout = plan.routine().layout();
		String sql = layout.statement().sql();

		try (CallableStatement statement = connection.prepareCall(sql)) {

			if (expectsResult) {
				try {
					registerOut(statement, layout.result(), routine.returnValue().orElseThrow(),
							plan.resultCarrier(), routine.schema(), connection);
				} catch (DriverFailure e) {
					throw bindingFailure(e, "the return value of " + routine.qualifiedName(), sql);
				}
			}
			for (int i = 0; i < args.length; i++) {
				CallPlan.Slot argument = plan.slots().get(i);
				Argument parameter = argument.argument();
				StatementLayout.Positions slot = argument.positions();
				PlsqlBoolean literals = argument.literals();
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
									argument, routine), argument, literals, routine, connection, log);
							sentAsLob = PlsqlSizes.sentAsLob(bound, parameter, connection);
						}
						if (sentAsLob) {
							statement.registerOutParameter(slot.out(), parameter.dataType().endsWith("RAW") ? Types.BLOB
									: Types.CLOB);
						} else {
							registerOut(statement, slot.out(), parameter, argument.carrier(), routine.schema(), connection);
						}
					} else {
						bindValue(statement, slot.in(), toDatabase(args[i], argument, routine), argument, literals,
								routine, connection, log);
					}
				} catch (DriverFailure e) {
					throw bindingFailure(e, parameter.name() + " of " + routine.qualifiedName(), sql);
				}
			}

			log.beforeRoundTrip();
			try {
				Jdbc.execute(statement, sql, routine.qualifiedName());
			} catch (SqlFailure e) {
				throw RefusedAtTheCall.explained(e, routine, args);
			}
			log.afterRoundTrip();
			try {
				// all read before any is set: a failure reading one leaves every PlsqlOut as it was, as in a block
				Object[] outs = readOutParameters(statement, routine, args, plan, connection, log);
				log.afterOuts();
				Object result = null;
				if (expectsResult) {
					try {
						result = decoder.decodeValue(statement, layout.result(),
								routine.returnValue().orElseThrow(), plan.result(), routine, connection, log, null);
					} catch (ScalarCodec.ConversionException e) {
						throw new PlsqlMappingException("the return value of " + routine.qualifiedName() + ": "
								+ e.getMessage(), e);
					}
				}
				if (outs != null) {
					for (int i = 0; i < outs.length; i++) {
						if (plan.slots().get(i).out() != null) {
							PlsqlOutAccess.set((PlsqlOut<?>) args[i], outs[i]);
						}
					}
				}
				return result;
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
	static Object toDatabase(Object value, CallPlan.Slot argument, RoutineMetadata routine) {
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

	/**
	 * Each {@code OUT}'s value, read but not yet set, at its argument's index; {@code null} when the routine has none.
	 */
	private Object[] readOutParameters(CallableStatement statement, RoutineMetadata routine, Object[] args,
			CallPlan plan, Connection connection, CallListener log) throws SQLException {
		Object[] outs = null;
		for (int i = 0; i < args.length; i++) {
			CallPlan.Slot argument = plan.slots().get(i);
			if (argument.out() != null) {
				Argument parameter = argument.argument();
				if (outs == null) {
					outs = new Object[args.length];
				}
				try {
					outs[i] = decoder.decodeValue(statement, argument.positions().out(), parameter, argument.out(),
							routine, connection, log, parameter.name());
				} catch (ScalarCodec.ConversionException e) {
					throw new PlsqlMappingException(parameter.name() + " of " + routine.qualifiedName() + ": "
							+ e.getMessage(), e);
				}
			}
		}
		return outs;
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
	private Object bindValue(CallableStatement statement, int position, Object value, CallPlan.Slot argument,
			PlsqlBoolean literals, RoutineMetadata routine, Connection connection, CallListener log)
			throws SQLException {
		Argument parameter = argument.argument();
		String schema = routine.schema();
		Object bindable = encoder.encode(value, parameter, literals, schema, connection);
		// what PL/SQL cannot hold, before the call (#215)
		PlsqlSizes.requireWithin(bindable, parameter, routine.qualifiedName(), connection);
		// a character the database's character set has not, which Oracle would replace, silently (#460)
		// a CLOB's text is checked as it goes in the temporary LOB, which the encoder made of it
		DatabaseCharset.requireHeld(bindable instanceof java.sql.Clob && !(bindable instanceof java.sql.NClob)
				? ScalarCodec.encode(value, ScalarCodec.ValueConversion.DEFAULT) : bindable, argument.scalar(),
				parameter.name() + " of " + routine.qualifiedName(), connection);
		log.bound(parameter.name(), bindable);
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
}
