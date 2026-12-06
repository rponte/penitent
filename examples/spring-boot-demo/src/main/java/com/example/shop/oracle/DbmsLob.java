package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * {@code DBMS_LOB}, whose routines are overloaded for a {@code CLOB}, a {@code BLOB} and a {@code BFILE}: a
 * {@code String} picks the {@code CLOB}'s, a {@code byte[]} the {@code BLOB}'s, of any size.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_LOB.html">
 *      DBMS_LOB, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_LOB")
public interface DbmsLob {

	/** Characters in the text. */
	@PlsqlRoutine("GETLENGTH")
	long getLength(String text);

	/** Bytes in the data. */
	@PlsqlRoutine("GETLENGTH")
	long getLength(byte[] data);

	/** {@code amount} characters from {@code offset}, the first being 1; {@code null} past the end. */
	String substr(String text, int amount, int offset);

	/** Where {@code pattern} is in the text, from 1; 0 when it is not. */
	long instr(String text, String pattern);
}
