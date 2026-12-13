package io.github.rponte.penitent.internal.convert;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * A text's bytes as the driver converts it, with {@code oracle.sql.CharacterSet}, in the database's character set,
 * which the driver's public {@code getStructAttrCsId} gives, documented as the one structure attributes travel in
 * (#215, #431). No round trip.
 */
public final class DatabaseCharset {

	private DatabaseCharset() {
	}

	/** The bytes of {@code text} in {@code charset}, or -1 when it is not known or the driver cannot convert it. */
	public static long bytesIn(String text, int charset) {
		if (charset < 0) {
			return -1;
		}
		try {
			return oracle.sql.CharacterSet.make(charset).convert(text).length;
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}

	/** The database character set's id, or -1 when the connection does not give it. */
	public static int of(Connection connection) {
		try {
			return connection.unwrap(oracle.jdbc.OracleConnection.class).getStructAttrCsId();
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}
}
