package com.example.shop.oracle.messaging;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_ALERT}: a session registers for an alert and waits for it; another signals it, and the alert is
 * delivered when the signaling transaction commits, never before, and never when it rolls back. Registering and
 * waiting are the session's, so the waiting side calls both on one connection, inside one transaction.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_ALERT.html">
 *      DBMS_ALERT, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_ALERT")
public interface DbmsAlert {

	/** This session waits for the alert from now on. */
	void register(String name);

	/** Signals the alert with a message, delivered when this transaction commits. */
	void signal(String name, String message);

	/**
	 * Waits up to {@code timeoutSeconds} for the alert: its message, and a status of 0 when it came, 1 when the wait
	 * timed out.
	 */
	void waitone(String name, PlsqlOut<String> message, PlsqlOut<Integer> status, int timeoutSeconds);

	/** This session no longer waits for the alert. */
	void remove(String name);
}
