package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_ASSERT}, which checks a name or quotes a literal before dynamic SQL uses it. What it refuses is the
 * routine's error, a {@code PlsqlRoutineRaisedException}, with Oracle's code: {@code ORA-44003} for a text that is
 * not a simple SQL name, {@code ORA-44001} for a schema that does not exist, {@code ORA-06502} for a literal with a
 * quote left alone.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_ASSERT.html">
 *      DBMS_ASSERT, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_ASSERT")
public interface DbmsAssert {

	/** The name, when it is a simple SQL name. */
	String simpleSqlName(String name);

	/** The schema's name, when the schema exists. */
	String schemaName(String name);

	/** The text as a SQL literal, in quotes; its own quotes must come doubled already. */
	String enquoteLiteral(String text);
}
