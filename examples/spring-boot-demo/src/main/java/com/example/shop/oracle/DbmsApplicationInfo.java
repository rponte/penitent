package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_APPLICATION_INFO}: what the session is doing, as a DBA sees it in {@code V$SESSION}. It is the session's,
 * so it is read back on the same connection, inside one transaction; set it back when done, as the connection returns
 * to the pool with it.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_APPLICATION_INFO.html">
 *      DBMS_APPLICATION_INFO, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_APPLICATION_INFO")
public interface DbmsApplicationInfo {

	void setModule(String moduleName, String actionName);

	/** Two {@code OUT}s. */
	void readModule(PlsqlOut<String> moduleName, PlsqlOut<String> actionName);

	void setClientInfo(String clientInfo);

	void readClientInfo(PlsqlOut<String> clientInfo);
}
