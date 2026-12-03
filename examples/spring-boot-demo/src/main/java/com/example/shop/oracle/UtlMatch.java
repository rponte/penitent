package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code UTL_MATCH}: how alike two texts are, as for a customer's name typed two ways.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/UTL_MATCH.html">
 *      UTL_MATCH, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("UTL_MATCH")
public interface UtlMatch {

	/** The edits that turn one text into the other; {@code -1} when either is {@code NULL}. */
	int editDistance(String s1, String s2);

	/** Jaro-Winkler's similarity, from 0, nothing alike, to 100, the same. */
	int jaroWinklerSimilarity(String s1, String s2);
}
