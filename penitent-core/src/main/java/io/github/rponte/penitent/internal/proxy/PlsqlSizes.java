package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * What a parameter of PL/SQL holds, and how the driver sends a value to it (#215). PL/SQL holds 32,767 bytes in a
 * {@code VARCHAR2}, a {@code CHAR}, a {@code LONG}, a {@code RAW} and a {@code LONG RAW}, counted in the database's
 * character set for a text, and in the national one for an {@code NVARCHAR2}. Above it, the value fails its
 * assignment to the parameter with {@code ORA-06502}, as if the routine had raised it: refused here, before the call.
 *
 * <p>From 32,767 bytes, in the database's character set, the driver sends a text as a {@code CLOB} and
 * bytes as a {@code BLOB}, as Oracle documents ("LOB binding for data larger than 32766 bytes"); an {@code IN OUT}'s
 * output must be registered the same, or the driver fails with {@code ORA-17012}, one byte below PL/SQL's limit.
 *
 * <p>An {@code NVARCHAR2} and an {@code NCHAR} are sent in the national character set, which PL/SQL holds them in, and
 * which Oracle recommends: sent in the database's, a text is converted there first, and a database of a character set
 * other than Unicode loses what it cannot hold, without a word.
 *
 * <p>The bytes of a text are counted as the driver converts it, with {@code oracle.sql.CharacterSet}, in the database's
 * character set, which the driver's public {@code getStructAttrCsId} gives, documented as the one structure attributes
 * travel in; the national one, which no public method gives, is read from {@code NLS_DATABASE_PARAMETERS}, only for a
 * text long enough to matter. A text of up to 10,922 characters never reaches 32,767 bytes, at three bytes a
 * character at most; one above 32,767 characters always does. When the count cannot be made, the value goes as before.
 */
final class PlsqlSizes {

	static final int LIMIT = 32_767;

	/** The most characters a text can have without reaching 32,767 bytes, in any character set: three bytes each. */
	private static final int ALWAYS_WITHIN = LIMIT / 3;

	private PlsqlSizes() {
	}

	/**
	 * Fails if {@code bound}, the value bound to {@code parameter}, is above what PL/SQL holds, naming the parameter,
	 * the size and the LOB to declare instead.
	 */
	static void requireWithin(Object bound, Argument parameter, String owner, Connection connection) {
		String type = parameter.dataType();
		if (bound instanceof byte[] bytes && isBytes(type)) {
			if (bytes.length > LIMIT) {
				throw refused(parameter, owner, "", bytes.length, "a BLOB");
			}
		} else if (bound instanceof String text && text.length() > ALWAYS_WITHIN) {
			if (isText(type)) {
				long size = bytesIn(text, databaseCharset(connection));
				if (size > LIMIT) {
					throw refused(parameter, owner, " in the database's character set", size, "a CLOB");
				}
			} else if (isNationalText(type)) {
				long size = bytesIn(text, nationalCharset(connection));
				if (size > LIMIT) {
					throw refused(parameter, owner, " in the national character set", size, "an NCLOB");
				}
			}
		}
	}

	/**
	 * Whether the driver sends {@code bound} as a LOB, so that an {@code IN OUT}'s output must be registered as one:
	 * bytes, or a text in the database's character set, of 32,767 bytes or more.
	 */
	static boolean sentAsLob(Object bound, Argument parameter, Connection connection) {
		String type = parameter.dataType();
		if (bound instanceof byte[] bytes) {
			return isBytes(type) && bytes.length >= LIMIT;
		}
		// an NVARCHAR2 goes in the national character set, where what PL/SQL holds is below the switch
		if (bound instanceof String text && text.length() > ALWAYS_WITHIN && isText(type)) {
			return bytesIn(text, databaseCharset(connection)) >= LIMIT;
		}
		return false;
	}

	private static PlsqlMappingException refused(Argument parameter, String owner, String counted, long size,
			String lob) {
		String type = parameter.dataType();
		String article = type.startsWith("N") ? "an " : "a ";
		return new PlsqlMappingException(parameter.name() + " of " + owner + " is " + article + type
				+ ", which PL/SQL holds up to 32,767 bytes" + counted + ", and the value is "
				+ String.format(Locale.ROOT, "%,d", size) + ": declare the parameter " + lob);
	}

	private static boolean isText(String type) {
		return type.equals("VARCHAR2") || type.equals("VARCHAR") || type.equals("CHAR") || type.equals("LONG");
	}

	private static boolean isNationalText(String type) {
		return type.equals("NVARCHAR2") || type.equals("NCHAR");
	}

	private static boolean isBytes(String type) {
		return type.equals("RAW") || type.equals("LONG RAW");
	}

	/** The bytes of {@code text} in {@code charset}, or -1 when it is not known or the driver cannot convert it. */
	private static long bytesIn(String text, int charset) {
		if (charset < 0) {
			return -1;
		}
		try {
			return oracle.sql.CharacterSet.make(charset).convert(text).length;
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}

	private static int databaseCharset(Connection connection) {
		try {
			return connection.unwrap(oracle.jdbc.OracleConnection.class).getStructAttrCsId();
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}

	/** The national character set's id, {@code AL16UTF16} or {@code UTF8}, the only two Oracle allows; or -1. */
	private static int nationalCharset(Connection connection) {
		try (PreparedStatement query = connection.prepareStatement("SELECT value FROM nls_database_parameters"
				+ " WHERE parameter = 'NLS_NCHAR_CHARACTERSET'"); ResultSet row = query.executeQuery()) {
			if (!row.next()) {
				return -1;
			}
			String name = row.getString(1);
			return "AL16UTF16".equals(name) ? oracle.sql.CharacterSet.AL16UTF16_CHARSET
					: "UTF8".equals(name) ? oracle.sql.CharacterSet.UTF8_CHARSET : -1;
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}
}
