package io.github.rponte.penitent.internal.proxy;

import java.sql.SQLException;

import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * The errors of a type that changed in the database after a connection first used it. The driver keeps, in each
 * connection, the type as it read it then, in a cache that its public methods do not clear: only a new connection reads
 * the new type, which neither the library nor a new proxy can bring about. So the error stays Oracle's, with its code,
 * which a pool such as HikariCP can act on, and says what to do.
 */
final class StaleTypes {

	/** {@code ORA-17049}: the driver's version of a type is not the database's. */
	static final int INCONSISTENT_TYPES = 17049;

	/**
	 * What the database answers to a value sent in an older shape of its type: {@code ORA-03101: invalid input data} on
	 * the 19c Autonomous Database, 23ai and 26ai, and {@code ORA-00600 [kope2_readstr232]}, an internal error, on the
	 * release updates that have the bug, 12.2, 21c, 19.19 on premises and 11.2 EE among them (#416, #537). Neither says the type changed:
	 * the library claims it only when the dictionary shows that the method no longer fits the type.
	 */
	static final java.util.Set<Integer> OLDER_SHAPE = java.util.Set.of(3101, 600);

	/** The internal error some release updates raise reading a value in an older shape of its object type. */
	static final String OLDER_SHAPE_BUG = "kope2_readstr";

	/**
	 * {@code ORA-03113}: the connection closed. Oracle 11.2.0.2 XE ends the server process for a value sent in an older
	 * shape of its object type, where 11.2.0.4 EE raises the {@code ORA-00600} above; a network or a database that went
	 * down closes it as well, so it says only that a type may have changed (#537).
	 */
	static final int CONNECTION_CLOSED = 3113;

	/**
	 * Whether {@code routine} sends or returns an object type, a RECORD or a collection, in which a value in an older
	 * shape of its type may travel: only such a call's {@code ORA-03113} may come from a type changed.
	 */
	static boolean carriesTypes(RoutineMetadata routine) {
		for (RoutineMetadata.Argument argument : routine.parameters()) {
			if (argument.isStruct() || argument.isCollection()) {
				return true;
			}
		}
		return routine.returnValue().map(value -> value.isStruct() || value.isCollection()).orElse(false);
	}

	private StaleTypes() {
	}

	/**
	 * {@code failure}, an {@code ORA-00600 [kope2_readstr232]} after which the dictionary could not be read, explained:
	 * measured on 12.2, 21c and 19.19 on premises, not on the 19c Autonomous Database nor 23ai and 26ai, it closes the
	 * connection, so that only the next call can say what changed (#416, #537). So is an {@code ORA-03113} of a call
	 * that carries types, as 11.2.0.2 XE's, which says only that a type may have changed (#537). Oracle's code,
	 * SQLState and message are kept, the original as the cause. Any other failure is returned as it is.
	 */
	static SqlFailure explainedLostConnection(SqlFailure failure, String routine) {
		SQLException cause = failure.failure().cause();
		if (cause.getErrorCode() == CONNECTION_CLOSED) {
			SQLException explained = new SQLException(cause.getMessage() + "\nThe connection closed during a call of "
					+ routine + ", which sends or returns an object type, a RECORD or a collection. Oracle 11.2.0.2 XE"
					+ " does so, ending its server process, for a value sent in an older shape of its object type: if a"
					+ " type of the routine changed in the database since this proxy described it, as a deploy does, the"
					+ " next call says what changed, as the proxy describes its types again; see \"Changing PL/SQL while"
					+ " the application runs\" in the documentation", cause.getSQLState(), cause.getErrorCode(), cause);
			return new SqlFailure(failure.failure().sql(), explained, failure.failure().phase());
		}
		if (cause.getErrorCode() != 600 || !String.valueOf(cause.getMessage()).contains(OLDER_SHAPE_BUG)) {
			return failure;
		}
		SQLException explained = new SQLException(cause.getMessage() + "\nOracle raises this internal error, in some"
				+ " of its release updates, for a value sent in an older shape of its object type: a type of " + routine
				+ " probably changed in the database since this proxy described it, as a deploy does, and the error"
				+ " closed the connection. The proxy describes its types again on the next call, which says what"
				+ " changed; see \"Changing PL/SQL while the application runs\" in the documentation", cause.getSQLState(),
				cause.getErrorCode(), cause);
		return new SqlFailure(failure.failure().sql(), explained, failure.failure().phase());
	}

	/** {@code failure}, its {@code ORA-17049} explained, keeping the code, the SQLState and the original as the cause. */
	static SqlFailure explained(SqlFailure failure) {
		SQLException cause = failure.failure().cause();
		if (cause.getErrorCode() != INCONSISTENT_TYPES) {
			return failure;
		}
		SQLException explained = new SQLException(cause.getMessage() + "\nThe driver keeps, in each connection, a type"
				+ " as it was when the connection first used it: the type changed in the database since, and only a new"
				+ " connection reads it. Restart the application, or renew the pool's connections; see \"Changing PL/SQL"
				+ " while the application runs\" in the documentation", cause.getSQLState(), cause.getErrorCode(), cause);
		return new SqlFailure(failure.failure().sql(), explained, failure.failure().phase());
	}
}
