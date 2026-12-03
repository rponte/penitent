package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_METADATA}: an object's DDL, as a {@code CLOB}, read into a {@code String}. {@code GET_DDL} has four more
 * parameters, each with a {@code DEFAULT}, left out by leaving them out.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_METADATA.html">
 *      DBMS_METADATA, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_METADATA")
public interface DbmsMetadata {

	/** The DDL of the session's object; {@code ORA-31603} for one that does not exist. */
	String getDdl(String objectType, String name);
}
