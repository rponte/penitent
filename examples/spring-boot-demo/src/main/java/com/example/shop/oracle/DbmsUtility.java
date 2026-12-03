package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_UTILITY}, Oracle's own, through its public synonym, as PL/SQL names it: the interface maps a package the
 * schema does not own, and Penitent reads its signatures from the dictionary as it reads the application's.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_UTILITY.html">
 *      DBMS_UTILITY, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_UTILITY")
public interface DbmsUtility {

	/** A hash of the name, from {@code base} to {@code base + hashSize - 1}, the same for the same name. */
	long getHashValue(String name, long base, long hashSize);

	/** The PL/SQL call stack at this point: the call itself, an anonymous block, is on it. */
	String formatCallStack();
}
