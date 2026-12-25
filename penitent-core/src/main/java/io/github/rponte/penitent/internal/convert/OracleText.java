package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A text: a {@code VARCHAR2}, a {@code CHAR}, their national kinds, a {@code LONG}. */
public final class OracleText extends Family implements OracleType {

	OracleText(OracleScalar declared) {
		super(declared);
	}

	/**
	 * An {@code OUT} {@code CHAR} or {@code NCHAR} without its padding, from 32,767 bytes registered as a
	 * {@code CLOB} (#215) and read whole; any other text as the driver gives it.
	 */
	@Override
	public Object read(java.sql.CallableStatement statement, int position, Class<?> declared, boolean out)
			throws java.sql.SQLException {
		Object value = super.read(statement, position, declared, out);
		if (!out || !isFixedLength()) {
			return value;
		}
		if (value instanceof java.sql.Clob clob) {
			value = clob.getSubString(1, Math.toIntExact(clob.length()));
		}
		return value instanceof String text ? withoutPadding(text) : value;
	}

	/** A {@code CHAR} or an {@code NCHAR}, which PL/SQL pads with blanks to its length. */
	private boolean isFixedLength() {
		String type = declared().type();
		return "CHAR".equals(type) || "NCHAR".equals(type);
	}

	/**
	 * An {@code OUT} or an {@code IN OUT} {@code CHAR} or {@code NCHAR} without the blanks PL/SQL padded it with (#216).
	 * A formal {@code CHAR} parameter has no length of its own: it takes the bind's, 32,767 characters, and PL/SQL pads
	 * the value to it as the routine assigns it, so that {@code 'ab'} and {@code 'ab  '} are the same bytes before they
	 * leave the routine, and no way of calling it tells them apart. The blanks, U+0020, and only they, are taken off: a
	 * tab or a line break is the routine's, and a value is never cut, as a shorter registration would cut it. A return
	 * value, an attribute, a field, an element and a cursor's column have the length Oracle declares, and stay as they
	 * come.
	 */
	static String withoutPadding(String text) {
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == ' ') {
			end--;
		}
		return end == text.length() ? text : text.substring(0, end);
	}

	@Override
	List<Class<?>> takes() {
		return TEXT_TAKES;
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return isDateTime(javaType) ? Texts.dateToText(declared(), articled(javaType)) : null;
	}

	@Override
	String readOwn(Class<?> javaType) {
		return Texts.textDateRefusal(declared(), javaType, "would be read from its text");
	}

	@Override
	String bothWaysOwn(Class<?> javaType) {
		return Texts.textDateRefusal(declared(), javaType, "would be written into its text and read from it");
	}

	/** A whole number as its text; one with a fraction, or not finite, refused (#199, #570). */
	@Override
	Object sentValue(Object value, Where where) {
		return TextConversions.numberAsText(value, declared(), where);
	}

	/**
	 * A national text in the national character set, which PL/SQL holds it in, as Oracle recommends: sent in the
	 * database's, a text failed above 32,767 bytes there, 10,922 characters of three bytes, though the parameter holds
	 * 16,383; and a database of a character set other than Unicode loses what it cannot hold (#215).
	 */
	@Override
	public void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException {
		String type = declared().type();
		if (bindable instanceof String text && ("NVARCHAR2".equals(type) || "NCHAR".equals(type))) {
			statement.setNString(position, text);
		} else {
			super.bind(statement, position, bindable, inOut, where, connection);
		}
	}

	/**
	 * A text of the database's character set that reaches 32,767 bytes in it, which the driver sends as a LOB; a
	 * national one goes in the national set, where what PL/SQL holds is below the switch.
	 */
	@Override
	public boolean sentAsLob(Object bound, io.github.rponte.penitent.internal.dialect.Session session) {
		String type = declared().type();
		return bound instanceof String text && text.length() > SqlTypes.ALWAYS_WITHIN
				&& (type.equals("VARCHAR2") || type.equals("VARCHAR") || type.equals("CHAR") || type.equals("LONG"))
				&& DatabaseCharset.bytesIn(text, session.charset()) >= SqlTypes.PLSQL_LIMIT;
	}

	/**
	 * A text above 32,767 bytes, which PL/SQL does not hold, counted in the character set it travels in: the
	 * database's, for a {@code CLOB} to hold it, or the national, for an {@code NCLOB}, which costs a round trip, once
	 * per physical connection (#215). A text of up to 10,922 characters never reaches it, uncounted.
	 */
	@Override
	void requirePlsqlLimit(Object bound, Where.Parameter where,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection) {
		if (!(bound instanceof String text) || text.length() <= SqlTypes.ALWAYS_WITHIN) {
			return;
		}
		String type = declared().type();
		if (type.equals("VARCHAR2") || type.equals("VARCHAR") || type.equals("CHAR") || type.equals("LONG")) {
			long size = DatabaseCharset.bytesIn(text, session.charset());
			if (size > SqlTypes.PLSQL_LIMIT) {
				throw new Refusal.PlsqlSize(type, " in the database's character set", size, "a CLOB").exception(where);
			}
		} else if (type.equals("NVARCHAR2") || type.equals("NCHAR")) {
			long size = DatabaseCharset.bytesIn(text, session.nationalCharset(connection));
			if (size > SqlTypes.PLSQL_LIMIT) {
				throw new Refusal.PlsqlSize(type, " in the national character set", size, "an NCLOB").exception(where);
			}
		}
	}
}
