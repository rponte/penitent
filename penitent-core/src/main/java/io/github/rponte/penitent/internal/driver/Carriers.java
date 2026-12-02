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
			return Optional.of(JsonAsText.INSTANCE);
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
	 */
	private enum BooleanAsNumber implements BlockCarrier {
		INSTANCE;

		@Override
		public String variableType() {
			return "BOOLEAN";
		}

		@Override
		public String input(String variable) {
			return variable + " := CASE ? WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;";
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
	 * Oracle's JSON type as its text, for a driver before 21: the database parses the text with {@code JSON(?)}, and
	 * makes a document text again with {@code JSON_SERIALIZE}, as a {@code CLOB}, so of any size. An {@code OUT} or an
	 * {@code IN OUT} takes only a bind of the JSON type itself: it is refused before the call, and never gets here.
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
}
