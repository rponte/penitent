package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code NUMBER}, a {@code FLOAT} and the integers, {@code NUMBER(p,0)}, {@code PLS_INTEGER}, {@code INTEGER} and their subtypes, told apart by the description it holds. */
public final class OracleNumber extends Family implements OracleType {

	OracleNumber(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return NUMBER_TAKES;
	}

	/**
	 * A number's text as a number, read the same way on every session (#199), and a fraction to an integer refused,
	 * which Oracle would round.
	 */
	@Override
	Object sentValue(Object value, Where where) {
		Object number = value instanceof CharSequence text ? TextConversions.numberOf(text.toString(), declared(), where)
				: value;
		if (number != null && declared().isInteger() && TextConversions.hasFraction(number)) {
			throw new Refusal.IntegerFraction(declared(), number).exception(where);
		}
		return number;
	}
}
