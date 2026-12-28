package com.example.shop.messaging;

/**
 * A message's recipient, Oracle's {@code SYS.AQ$_AGENT}: a subscriber of the queue by its {@code name}; an
 * {@code address} and a {@code protocol} only for a queue of another database, which this one is not.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/advanced-queuing-AQ-types.html">
 *      AQ$_AGENT, in Oracle's PL/SQL Packages and Types Reference</a>
 */
public record Recipient(String name, String address, Integer protocol) {

	/** A subscriber of this database's queue, by its name. */
	public static Recipient named(String name) {
		return new Recipient(name, null, null);
	}
}
