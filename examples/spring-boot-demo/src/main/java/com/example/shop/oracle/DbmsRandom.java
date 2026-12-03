package com.example.shop.oracle;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_RANDOM}: an overloaded {@code VALUE}, picked by the Java signature, and a seed that lives in the session,
 * as a package's state does: it holds between calls on the same connection, inside one transaction.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_RANDOM.html">
 *      DBMS_RANDOM, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_RANDOM")
public interface DbmsRandom {

	/** A number from {@code low}, included, to {@code high}, excluded. */
	BigDecimal value(BigDecimal low, BigDecimal high);

	/** A number from 0, included, to 1, excluded. */
	BigDecimal value();

	/** Seeds the session's generator: the same seed, the same numbers after it. */
	void seed(String seed);

	/** A text of {@code length} characters: {@code "U"} upper-case letters, {@code "X"} upper-case and digits. */
	String string(String option, int length);
}
