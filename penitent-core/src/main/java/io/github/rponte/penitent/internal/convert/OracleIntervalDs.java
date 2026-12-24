package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** An {@code INTERVAL DAY TO SECOND}, as a {@code Duration} or its text. */
public final class OracleIntervalDs extends Family implements OracleType {

	OracleIntervalDs(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return List.of(java.time.Duration.class, String.class);
	}

	/** A text as Oracle's literal or ISO 8601, and a {@code Duration}, within the type's precisions (#203). */
	@Override
	Object sentValue(Object value, Where where) {
		if (value instanceof CharSequence text) {
			return IntervalText.duration(text.toString(), declared(), where);
		}
		return value instanceof java.time.Duration duration ? IntervalText.checked(duration, declared(), where)
				: value;
	}
}
