package io.github.rponte.penitent.internal.convert;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.PreparedStatement;
import java.sql.SQLException;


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
		if (checks(sent, target)) {
			requireHeld(sent, target, what, io.github.rponte.penitent.internal.dialect.Session.of(connection));
		}
	}

	/** As {@link #requireHeld(Object, OracleScalar, Where, Connection)}, with the connection's session. */
	public static void requireHeld(Object sent, OracleScalar target, Where what,
			io.github.rponte.penitent.internal.dialect.Session session) {
		requireHeld(sent, target, what, -1, session);
	}

	/** As above, for the element at {@code index} of {@code what}, which it names only if it refuses it. */
	public static void requireHeld(Object sent, OracleScalar target, Where what, int index,
			io.github.rponte.penitent.internal.dialect.Session session) {
		if (!checks(sent, target)) {
			return;
		}
		String text = (String) sent;
		int charset = session.charset();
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
		byte[] replaced = set.convertWithReplacement(new String(Character.toChars(missing)));
		String instead = set.toStringWithReplacement(replaced, 0, replaced.length);
		throw new Refusal.CharacterNotHeld(target, String.valueOf(set), missing, instead)
				.exception(Where.at(what, index));
	}

	/** A text with a character beyond ASCII, to a type in the database's character set, or to a block's bind. */
	private static boolean checks(Object sent, OracleScalar target) {
		return sent instanceof String text && !ascii(text)
				&& (target == null || (target.isText() && !target.isInNationalSet()));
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
