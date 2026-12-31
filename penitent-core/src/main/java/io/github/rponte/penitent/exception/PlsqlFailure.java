package io.github.rponte.penitent.exception;

import java.sql.SQLException;

/**
 * A database failure, with the point of the call where it happened.
 *
 * @param sql the statement that failed; null when the failure happened before there was one
 * @param cause the failure, with Oracle's code and message
 * @param phase the point of the call where it happened
 */
public record PlsqlFailure(String sql, SQLException cause, Phase phase) {

	public enum Phase {
		/** While obtaining or releasing the connection. */
		CONNECTION,
		/** While reading the dictionary, to discover the routine's signature or its types. */
		DICTIONARY,
		/** While preparing the call, before it reaches the database. */
		PREPARATION,
		/** During the call, with the routine running. */
		EXECUTION,
		/**
		 * While reading the return value and the {@code OUT} parameters, after the call. A cursor
		 * only runs its query here, so an error in that query still belongs to the routine.
		 */
		RESULT,
		/** While beginning, committing or rolling back a transaction of {@code PlsqlTransactions}. */
		TRANSACTION
	}

	/**
	 * The codes that say nothing about the routine's logic, as inclusive ranges. The ranges come from
	 * the {@code SQLSTATE} classes in the Oracle documentation (60000 to 64000, 66000, 67000, 69000
	 * and 90000), plus some individual codes.
	 */
	private static final int[][] NOT_FROM_ROUTINE = {
			// the routine never ran, or the call did not compile
			{ 4060, 4069 }, { 6508, 6508 }, { 6550, 6550 },
			// system errors
			{ 370, 429 }, { 600, 899 }, { 6430, 6449 }, { 7200, 7999 }, { 9700, 9999 },
			// server and background processes
			{ 100, 120 }, { 440, 569 },
			// resources and concurrency
			{ 18, 35 }, { 50, 68 }, { 2376, 2399 }, { 4020, 4039 }, { 8177, 8177 }, { 30006, 30006 },
			// connection, session and driver
			{ 1012, 1013 }, { 1017, 1017 }, { 2700, 2899 }, { 3100, 3199 }, { 6000, 6149 }, { 6250, 6429 },
			{ 6600, 6999 }, { 12100, 12299 }, { 12500, 12599 }, { 17000, 17999 },
			// XA, two-task and SQL*Connect
			{ 150, 159 }, { 570, 599 }, { 6200, 6249 }, { 7000, 7199 },
			// debug events
			{ 10000, 10999 },
			// files, redo and licensing
			{ 200, 369 }, { 430, 439 }, { 1100, 1250 },
			// PL/SQL internal failure
			{ 6500, 6501 },
			// an object the session no longer has, as of a type replaced in the database with FORCE (#184, A3)
			{ 21700, 21700 },
	};

	/**
	 * Whether the failure came from the routine's execution: a {@code RAISE_APPLICATION_ERROR}, but
	 * also a {@code NO_DATA_FOUND} or a violated constraint. Left out is whatever happened at another
	 * point of the call and, even with the routine running, any infrastructure failure or failure of
	 * the call itself.
	 *
	 * <p><b>Only an error the database sent.</b> The driver keeps Oracle's own report of such an error,
	 * an {@code oracle.jdbc.OracleDatabaseException}, as the cause of its {@code SQLException}: measured
	 * with drivers 19, 21 and 23, on 23ai and 19c. An error the driver raises itself, in the client, has
	 * none, whatever its code: {@code ORA-17001} binding a number beyond {@code NUMBER}'s range,
	 * {@code ORA-17004}, or driver 23's {@code ORA-18722}, outside the driver's old range of codes. Nor
	 * has a failure of the driver itself, which the library wraps with code 0 when it aborts the
	 * connection. None of these says anything about the routine (#141).
	 *
	 * <p><b>A constraint the routine declares is its own.</b> A {@code NOT NULL} or a range on a formal
	 * parameter, such as {@code POSITIVE}, {@code SIMPLE_INTEGER} or {@code PLS_INTEGER}, is checked by
	 * Oracle when it assigns the value, before the routine's first line, as if the routine checked it
	 * there: it counts as the routine's error, as does the same constraint on its return value.
	 *
	 * <p>The error stack is not part of the criterion, and an {@code ORA-06550} is always treated as
	 * a failure of the call, even when it comes from dynamic SQL inside the routine; but for
	 * {@code ORA-00902} with no {@code ORA-06512}, which the routine never gave (#691). Measured on
	 * 11.2, 12.2 and 26ai: the routine's own {@code ORA-00902}, raised or from dynamic SQL, always
	 * comes with an {@code ORA-06512} that names it; without one, the call failed on a type it sent,
	 * as when the type was replaced in the database, which Oracle 11.2 reports so, and plain JDBC on
	 * every version, where the library gets {@code ORA-21700} from 12.2 on.
	 */
	public boolean raisedByRoutine() {
		if (phase != Phase.EXECUTION && phase != Phase.RESULT) {
			return false;
		}
		if (!sentByTheDatabase()) {
			return false;
		}
		int code = cause.getErrorCode();
		if (code == INVALID_DATATYPE && (cause.getMessage() == null || !cause.getMessage().contains("ORA-06512"))) {
			return false;
		}
		for (int[] range : NOT_FROM_ROUTINE) {
			if (code >= range[0] && code <= range[1]) {
				return false;
			}
		}
		return true;
	}

	/** {@code ORA-00902: invalid datatype}: the routine's own only with an {@code ORA-06512} (#691). */
	private static final int INVALID_DATATYPE = 902;

	/** Oracle's report anywhere in the chain of causes: the library may wrap the error to explain it. */
	private boolean sentByTheDatabase() {
		for (Throwable t = cause; t != null; t = t.getCause()) {
			if (t instanceof oracle.jdbc.OracleDatabaseException) {
				return true;
			}
		}
		return false;
	}
}
