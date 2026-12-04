package io.github.rponte.penitent.internal.driver;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Optional;

import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** The carriers of a call, from the profile of its connection: one for each type its driver does not know. */
public final class Carriers {

	private final DriverProfile profile;

	private Carriers(DriverProfile profile) {
		this.profile = profile;
	}

	public static Carriers of(DriverProfile profile) {
		return new Carriers(profile);
	}

	/** The carrier of the argument, or empty when the driver knows its type. */
	public Optional<Carrier> of(Argument argument) {
		if (argument.isJson() && !profile.knowsJson()) {
			return Optional.of(argument.isOut() && !argument.isReturnValue() ? JsonVariable.INSTANCE : JsonAsText.INSTANCE);
		}
		if (argument.isBoolean() && argument.isOut() && profile.misreadsNullBooleanOutputs()) {
			return Optional.of(BooleanAsNumber.INSTANCE);
		}
		return Optional.empty();
	}

	/**
	 * A PL/SQL {@code BOOLEAN} that comes back, as a return value, an {@code OUT} or an {@code IN OUT}, with driver 23
	 * or later before Oracle 23ai, which reads a {@code NULL} one as {@code false} (#138): the routine sets a local
	 * {@code BOOLEAN}, which the block hands back as {@code 1}, {@code 0} or {@code NULL}, a {@code NUMBER} the driver
	 * reads right; an {@code IN OUT}'s value goes in the same way. Documented PL/SQL only, and the routine runs once.
	 * A {@code BOOLEAN} inside a RECORD or a collection crosses as the composite's number already, and is read right.
	 *
	 * <p>The input is a comparison, {@code (? = 1)}, not a {@code CASE}: {@code 1}, {@code 0} and {@code NULL} give
	 * {@code TRUE}, {@code FALSE} and {@code NULL} the same, and the block has no branch before the call. On Oracle
	 * 21c (21.3), a branch that depends on a run-time value, a {@code CASE} or an {@code IF}, before a call with a
	 * {@code JSON} {@code OUT} bind fails with {@code ORA-00600 [kollAdjustDuration - compile time VBL, run time RBL]},
	 * with drivers 21 and 23; 26ai runs the same block. Measured, with no public reference to the error (#315). The
	 * output's {@code CASE} comes after the call, where it does not fail.
	 */
	private enum BooleanAsNumber implements BlockCarrier {
		INSTANCE;

		@Override
		public String variableType() {
			return "BOOLEAN";
		}

		@Override
		public String input(String variable) {
			return variable + " := (? = 1);";
		}

		@Override
		public String output(String variable) {
			return "? := CASE WHEN " + variable + " THEN 1 WHEN NOT " + variable + " THEN 0 END;";
		}

		@Override
		public void bind(CallableStatement statement, int position, Object value) throws SQLException {
			statement.setObject(position, Boolean.TRUE.equals(value) ? java.math.BigDecimal.ONE
					: java.math.BigDecimal.ZERO, Types.NUMERIC);
		}

		@Override
		public void bindNull(CallableStatement statement, int position) throws SQLException {
			statement.setNull(position, Types.NUMERIC);
		}

		@Override
		public void registerOut(CallableStatement statement, int position) throws SQLException {
			statement.registerOutParameter(position, Types.NUMERIC);
		}
	}

	/**
	 * Oracle's JSON type as its text, for a driver before 21, as an {@code IN} and a return value: the database parses
	 * the text with {@code JSON(?)}, and makes a document text again with {@code JSON_SERIALIZE}, as a {@code CLOB}, so
	 * of any size. Inside a block too, around the call, when another argument needs one.
	 */
	private enum JsonAsText implements Carrier {
		INSTANCE;

		@Override
		public String placeholder() {
			return "JSON(?)";
		}

		@Override
		public String result(String call) {
			return "JSON_SERIALIZE(" + call + " RETURNING CLOB)";
		}

		@Override
		public void bind(CallableStatement statement, int position, Object value) throws SQLException {
			statement.setObject(position, value);
		}

		@Override
		public void bindNull(CallableStatement statement, int position) throws SQLException {
			statement.setNull(position, Types.VARCHAR);
		}

		@Override
		public void registerOut(CallableStatement statement, int position) throws SQLException {
			statement.registerOutParameter(position, Types.CLOB);
		}
	}

	/**
	 * Oracle's JSON type as an {@code OUT} or an {@code IN OUT}, for a driver before 21, which binds no JSON (#238): the
	 * routine takes a local {@code JSON} variable, which {@code JSON(?)} sets from the text before the call, for an
	 * {@code IN OUT}, and {@code JSON_SERIALIZE} hands back as a {@code CLOB} after it, so of any size. Measured on 21c
	 * and 23ai with drivers 19, 21 and 23: objects, arrays, scalars at the top, {@code NULL} and 100,000 characters,
	 * both ways; a text that is not JSON fails in {@code JSON(?)}, before the routine runs.
	 */
	private enum JsonVariable implements BlockCarrier {
		INSTANCE;

		@Override
		public String variableType() {
			return "JSON";
		}

		@Override
		public String input(String variable) {
			return variable + " := " + JsonAsText.INSTANCE.placeholder() + ";";
		}

		@Override
		public String output(String variable) {
			return "? := " + JsonAsText.INSTANCE.result(variable) + ";";
		}

		@Override
		public void bind(CallableStatement statement, int position, Object value) throws SQLException {
			JsonAsText.INSTANCE.bind(statement, position, value);
		}

		@Override
		public void bindNull(CallableStatement statement, int position) throws SQLException {
			JsonAsText.INSTANCE.bindNull(statement, position);
		}

		@Override
		public void registerOut(CallableStatement statement, int position) throws SQLException {
			JsonAsText.INSTANCE.registerOut(statement, position);
		}
	}
}
