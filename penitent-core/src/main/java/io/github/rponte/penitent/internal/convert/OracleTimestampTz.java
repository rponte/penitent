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
}
