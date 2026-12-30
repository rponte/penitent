package io.github.rponte.penitent.internal.driver;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Optional;

import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/** The carriers of a call, from the profile of its connection: one for each type its driver does not know. */
public final class Carriers {

	private final DriverProfile profile;
	/** The carriers of the {@code INDEX BY VARCHAR2} arguments, by their position in the dictionary (#227). */
	private final java.util.Map<Integer, IndexByText> byText;
	/**
	 * The carriers of the arguments of types a package declares on 11.2, a RECORD, a {@code %ROWTYPE}, a
	 * {@code TABLE OF} or a {@code VARRAY}, by their position in the dictionary (#452).
	 */
	private final java.util.Map<Integer, BlockCarrier> packageTypes;

	private Carriers(DriverProfile profile, java.util.Map<Integer, IndexByText> byText,
			java.util.Map<Integer, BlockCarrier> packageTypes) {
		this.profile = profile;
		this.byText = byText;
		this.packageTypes = packageTypes;
	}

	public static Carriers of(DriverProfile profile) {
		return new Carriers(profile, java.util.Map.of(), java.util.Map.of());
	}

	/**
	 * These carriers, and the {@code INDEX BY VARCHAR2} arguments' at their positions in the dictionary, a return
	 * value's 0, which the plan resolves from each collection's description (#227).
	 */
	public Carriers byText(java.util.Map<Integer, IndexByText> carriers) {
		return new Carriers(profile, java.util.Map.copyOf(carriers), packageTypes);
	}

	/**
	 * These carriers, and the arguments' of types a package declares, a RECORD, a {@code %ROWTYPE}, a {@code TABLE OF}
	 * or a {@code VARRAY}, at their positions in the dictionary, a return value's 0, where the driver binds no such
	 * type (#452).
	 */
	public Carriers packageTypes(java.util.Map<Integer, ? extends BlockCarrier> carriers) {
		return new Carriers(profile, byText, java.util.Map.copyOf(carriers));
	}

	/** The carrier of the argument, or empty when the driver knows its type. */
	public Optional<Carrier> of(Argument argument) {
		IndexByText text = byText.get(argument.position());
		if (text != null && argument.isIndexBy()) {
			return Optional.of(text);
		}
		BlockCarrier packaged = packageTypes.get(argument.position());
		if (packaged != null && (argument.isStruct() || argument.isCollection())) {
			return Optional.of(packaged);
		}
		// beside an INDEX BY VARCHAR2, whose block branches before the call, JSON goes as text: a JSON output bound after
		// a branch fails with ORA-00600 on 21c and 23ai, 23.9, with drivers 21 and 23; 26ai runs it (#315, #227)
		if (argument.isJson() && (!profile.knowsJson() || !byText.isEmpty())) {
			return Optional.of(argument.isOut() && !argument.isReturnValue() ? JsonVariable.INSTANCE : JsonAsText.INSTANCE);
		}
		if (argument.isBoolean() && (!profile.bindsPlsqlBoolean()
				|| argument.isOut() && profile.misreadsNullBooleanOutputs())) {
			return Optional.of(BooleanAsNumber.INSTANCE);
		}
		if (argument.isIn() && argument.isOut() && isPlsInteger(argument)) {
			return Optional.of(PlsIntegerVariable.INSTANCE);
		}
		return Optional.empty();
	}

	/** {@code PLS_INTEGER}, {@code BINARY_INTEGER} or one of their subtypes, which the dictionary names alike. */
	private static boolean isPlsInteger(Argument argument) {
		return "BINARY_INTEGER".equals(argument.dataType()) || "PLS_INTEGER".equals(argument.dataType());
	}

	/**
	 * An {@code IN OUT} of {@code PLS_INTEGER} or {@code BINARY_INTEGER}, or of a subtype of theirs, such as
	 * {@code NATURALN}, {@code POSITIVEN}, {@code SIMPLE_INTEGER} or one with a {@code RANGE}: the routine takes a local
	 * {@code PLS_INTEGER}, set from a {@code NUMBER} before the call and handed back as one after it.
	 *
	 * <p>Bound directly, as a {@code NUMBER}, Oracle converted it to the formal's type and checked none of the
	 * subtype's constraints (#484): a {@code NULL} went into a {@code NATURALN}, a {@code -1} into a {@code NATURAL},
	 * with no error, where an {@code IN} gets {@code ORA-06502}. Measured on 12.2, 19c, 21c, 23ai and 26ai, with drivers 19, 21 and 23: an {@code IN OUT}
	 * checks its type's constraints only when the actual parameter is of the formal's base type, here a
	 * {@code PLS_INTEGER}. So the variable gets {@code ORA-06502} for a {@code NULL} or a value out of range, and
	 * {@code ORA-01426} beyond {@code PLS_INTEGER}, before the routine runs, as the routine's error.
	 *
	 * <p>The dictionary does not tell a subtype from {@code PLS_INTEGER} itself, both {@code BINARY_INTEGER} in
	 * {@code ALL_ARGUMENTS}, and needs not: the variable is the base type, and Oracle checks the formal's own
	 * constraints as it passes it. A subtype of {@code NUMBER}, {@code NOT NULL}, needs no carrier: Oracle checks it
	 * against the {@code NUMBER} bound.
	 */
	private enum PlsIntegerVariable implements BlockCarrier {
		INSTANCE;

		@Override
		public String variableType() {
			return "PLS_INTEGER";
		}

		@Override
		public String input(String variable) {
			return variable + " := ?;";
		}

		@Override
		public String output(String variable) {
			return "? := " + variable + ";";
		}

		@Override
		public void bind(CallableStatement statement, int position, Object value) throws SQLException {
			statement.setObject(position, value, Types.NUMERIC);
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
	 * A PL/SQL {@code BOOLEAN} on a database that binds none, Oracle 11.2, in every direction (#452); and one that comes
	 * back, as a return value, an {@code OUT} or an {@code IN OUT}, with driver 23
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
