package io.github.rponte.penitent.internal.convert;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Locale;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text as the driver converts it, with {@code oracle.sql.CharacterSet}, into the database's character set, which
 * the driver's public {@code getStructAttrCsId} gives, documented as the one structure attributes travel in (#215,
 * #431). No round trip.
 *
 * <p>A character the set cannot hold, as an emoji, a '€' or a Chinese one in WE8DEC, is replaced on the way in,
 * silently, by the set's own replacement, as '¿' (#460). Measured on 12.2 in WE8DEC, at every point a text goes in
 * the database's character set: a parameter, {@code IN} and {@code IN OUT}, a {@code CHAR}, a {@code CLOB}, an
 * attribute, a field, a column of a {@code %ROWTYPE}, a collection's element and a block's bind. The driver's
 * {@code convert} refuses exactly those characters, with {@code ORA-17155}, and takes the ones the set has, as 'ç' and
 * 'Œ' in WE8DEC, drivers 19 and 23 alike; its {@code convertWithReplacement} gives what Oracle puts instead.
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
			return set(charset).convert(text).length;
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}

	/**
	 * The national character set's id, {@code AL16UTF16} or {@code UTF8}, the only two Oracle allows, read from the
	 * database, a round trip; or -1. Read once per physical connection, by its {@code Session} (#562).
	 */
	public static int readNational(Connection connection) {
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

	/**
	 * The database character set's id, or -1 when the connection does not give it, read from the driver without a
	 * round trip. Kept per physical connection by its {@code Session} (#562).
	 */
	public static int of(Connection connection) {
		try {
			return connection.unwrap(oracle.jdbc.OracleConnection.class).getStructAttrCsId();
		} catch (SQLException | RuntimeException e) {
			return -1;
		}
	}

	/**
	 * Fails if {@code sent}, a text going to {@code target} in the database's character set, has a character the set
	 * cannot hold, naming {@code what}, as {@code "VC of APP.T_OBJ"}, the character and the set (#460). Nothing for a
	 * target in the national character set, which Oracle allows only in Unicode, nor for a database in Unicode, nor
	 * where the set is not known. {@code target} is {@code null} for a block's bind, which has no declared type.
	 */
	public static void requireHeld(Object sent, OracleScalar target, Where what, Connection connection) {
		if (!(sent instanceof String text) || ascii(text)) {
			return;
		}
		if (target != null && (!target.isText() || target.isInNationalSet())) {
			return;
		}
		int charset = io.github.rponte.penitent.internal.dialect.Session.of(connection).charset(connection);
		if (charset < 0) {
			return;
		}
		oracle.sql.CharacterSet set;
		try {
			set = set(charset);
			if (set.isUnicode()) {
				return;
			}
			set.convert(text);
			return;
		} catch (SQLException e) {
			// a character the set has not: which one, below
			set = set(charset);
		} catch (RuntimeException e) {
			return;
		}
		int missing = firstMissing(text, set);
		if (missing < 0) {
			return;
		}
		String character = new String(Character.toChars(missing));
		byte[] replaced = set.convertWithReplacement(character);
		String instead = set.toStringWithReplacement(replaced, 0, replaced.length);
		String subject = target == null ? what.shown() + " goes in the database's character set, " + set
				: what.shown() + " is " + target.declaredWithArticle() + ", and the database's character set, " + set;
		throw new PlsqlMappingException(subject + ", has no '" + character + "' (U+"
				+ String.format(Locale.ROOT, "%04X", missing) + "): Oracle would put '" + instead + "' in its place,"
				+ " silently. Send it to an NVARCHAR2, an NCHAR or an NCLOB, which the national character set holds,"
				+ " or leave it out in Java");
	}

	private static boolean ascii(String text) {
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) >= 0x80) {
				return false;
			}
		}
		return true;
	}

	/** The first code point of {@code text} that {@code set} cannot convert, or -1. */
	private static int firstMissing(String text, oracle.sql.CharacterSet set) {
		return text.codePoints().filter(point -> point >= 0x80).filter(point -> {
			try {
				set.convert(new String(Character.toChars(point)));
				return false;
			} catch (SQLException e) {
				return true;
			}
		}).findFirst().orElse(-1);
	}

	/**
	 * The driver's set: {@code make} gives the same instance for an id each time, from any thread, measured with
	 * drivers 19 and 23, in about 6 ns once warm; the driver keeps and shares them itself, so nothing is kept here.
	 */
	private static oracle.sql.CharacterSet set(int charset) {
		return oracle.sql.CharacterSet.make(charset);
	}
}
