package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code RAW} or a {@code LONG RAW}, which Penitent carries only as a {@code byte[]} (#503): its own refusals decide, with no table. */
public final class OracleRaw extends Family implements OracleType {

	OracleRaw(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return null;
	}

	@Override
	String sentOwn(Class<?> javaType) {
		// a Character too, which the driver sent as a text of one character: 'b' arrived as the byte 0x0B (#496)
		if (isCharacter(javaType) || CharSequence.class.isAssignableFrom(javaType)) {
			return Texts.textToRaw(declared(), javaType);
		}
		// any other type but byte[] (#503): an enum or a Boolean went as its text, which Oracle read as hexadecimal
		return Texts.isNotBytes(javaType) ? Texts.notBytes(declared(), javaType, true) : null;
	}

	@Override
	String readOwn(Class<?> javaType) {
		if (Texts.isRawAsText(javaType)) {
			return declared().withArticle() + ", and " + textName(javaType) + " would be read from it as hexadecimal,"
					+ " \"1A\" for one byte: declare a byte[], and read it as new String(bytes, StandardCharsets.UTF_8), or"
					+ " HexFormat.of().formatHex(bytes) for hexadecimal";
		}
		return Texts.isNotBytes(javaType) ? Texts.notBytes(declared(), javaType, false) : null;
	}

	@Override
	String bothWaysOwn(Class<?> javaType) {
		if (Texts.isRawAsText(javaType)) {
			return declared().withArticle() + ", and " + textName(javaType) + " would be written as hexadecimal and read"
					+ " from it as hexadecimal, \"1A\" for one byte: declare a byte[], as"
					+ " text.getBytes(StandardCharsets.UTF_8) and new String(bytes, StandardCharsets.UTF_8), or HexFormat"
					+ " for hexadecimal";
		}
		return Texts.isNotBytes(javaType) ? Texts.notBytes(declared(), javaType, true) : null;
	}

	/** Bytes that reach 32,767, which the driver sends as a {@code BLOB}. */
	@Override
	public boolean sentAsLob(Object bound, io.github.rponte.penitent.internal.dialect.Session session) {
		String type = declared().type();
		return bound instanceof byte[] bytes && (type.equals("RAW") || type.equals("LONG RAW"))
				&& bytes.length >= SqlTypes.PLSQL_LIMIT;
	}

	@Override
	public int sentAsLobSqlType() {
		return java.sql.Types.BLOB;
	}

	/** Bytes above 32,767, which PL/SQL does not hold: a {@code BLOB} holds them (#215). */
	@Override
	void requirePlsqlLimit(Object bound, Where.Parameter where,
			io.github.rponte.penitent.internal.dialect.Session session, java.sql.Connection connection) {
		String type = declared().type();
		if (bound instanceof byte[] bytes && (type.equals("RAW") || type.equals("LONG RAW"))
				&& bytes.length > SqlTypes.PLSQL_LIMIT) {
			throw new Refusal.PlsqlSize(type, "", bytes.length, "a BLOB").exception(where);
		}
	}
}
