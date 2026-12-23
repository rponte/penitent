package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code DATE}: a date and a time, to the second, without a time zone. */
public final class OracleDate extends Family implements OracleType {

	OracleDate(OracleScalar declared) {
		super(declared);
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
