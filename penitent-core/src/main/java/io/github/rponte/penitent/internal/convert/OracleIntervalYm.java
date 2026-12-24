package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** An {@code INTERVAL YEAR TO MONTH}, as a {@code Period} or its text. */
public final class OracleIntervalYm extends Family implements OracleType {

	OracleIntervalYm(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(java.time.Period.class, String.class);
	}

	/** A text as Oracle's literal or ISO 8601, and a {@code Period}, within the type's precision (#203). */
	@Override
	Object sentValue(Object value, Where where) {
		if (value instanceof CharSequence text) {
			return IntervalText.period(text.toString(), declared(), where);
		}
		return value instanceof java.time.Period period ? IntervalText.checked(period, declared(), where) : value;
	}
}
