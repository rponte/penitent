package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code TIMESTAMP WITH TIME ZONE} or {@code WITH LOCAL TIME ZONE}: an instant, with its zone or in the session's. */
public final class OracleTimestampTz extends Family implements OracleType {

	OracleTimestampTz(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return ZONED_TAKES;
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return CharSequence.class.isAssignableFrom(javaType) ? Texts.textToDate(declared()) : null;
	}

	@Override
	public String timeZoneRefusal(Class<?> javaType) {
		return Texts.zonedTimeZoneRefusal(javaType);
	}

	/**
	 * An instant, for a {@code WITH LOCAL TIME ZONE}, in the bytes the library builds, as driver 19 builds them
	 * without the value's offset; a {@code WITH TIME ZONE}'s goes as it is (see {@code OracleTimeZoneCodec}).
	 */
	@Override
	Object forStruct(Object held, java.sql.Connection connection) throws java.sql.SQLException {
		return OracleTimeZoneCodec.forComposite(declared().type(), held, connection);
	}

	/**
	 * An {@code IN OUT} of a local time zone as the type it is registered with, the instant's local time in the
	 * database's zone, as an element's: as a {@code TIMESTAMP WITH TIME ZONE}, the driver failed with
	 * {@code ORA-17012} (#510). An {@code IN} goes as one, which Oracle converts.
	 */
	@Override
	public void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException {
		String type = declared().type();
		if (inOut && "TIMESTAMP WITH LOCAL TIME ZONE".equals(type)) {
			statement.setObject(position, OracleTimeZoneCodec.forComposite(type, bindable, connection));
		} else {
			super.bind(statement, position, bindable, inOut, where, connection);
		}
	}
}
