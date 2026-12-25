package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code TIMESTAMP}: a date and a time, with a fraction, without a time zone. */
public final class OracleTimestamp extends Family implements OracleType {

	OracleTimestamp(OracleScalar declared) {
		super(declared);
	}

	/** As a local date and time, by the column's code: see {@link ScalarCodec#readLocalColumn}. */
	@Override
	public Object read(java.sql.ResultSet rs, int column, Class<?> declared, int code) throws java.sql.SQLException {
		return ScalarCodec.readLocalColumn(rs, column, declared, code);
	}

	@Override
	List<Class<?>> takes() {
		return LOCAL_TAKES;
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return CharSequence.class.isAssignableFrom(javaType) ? Texts.textToDate(declared()) : null;
	}

	@Override
	public String timeZoneRefusal(Class<?> javaType) {
		return Texts.localTimeZoneRefusal(upperType(), javaType);
	}
}
