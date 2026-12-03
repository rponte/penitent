package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code UTL_RAW}: a {@code RAW} is a {@code byte[]}, both ways.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/UTL_RAW.html">
 *      UTL_RAW, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("UTL_RAW")
public interface UtlRaw {

	/** The text's bytes, in the database's character set. */
	byte[] castToRaw(String text);

	/** The bytes read back as a text. */
	String castToVarchar2(byte[] data);

	/** The bytes of {@code a} and {@code b}, exclusive-ored. */
	byte[] bitXor(byte[] a, byte[] b);
}
