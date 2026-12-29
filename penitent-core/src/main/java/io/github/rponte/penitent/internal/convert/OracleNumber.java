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
		requireWithinDeclaration(number, where);
		return number;
	}

	/**
	 * A {@code NUMBER(p,s)}'s precision and scale, where PL/SQL keeps them: an attribute, a field, a column, an
	 * element, a block's declared scalar (#659). Measured on 26ai, a value bound into a composite's {@code NUMBER(10,2)}
	 * reached the routine whole, {@code 1.555} and {@code 123456789.5} alike, to be rounded or refused only where the
	 * routine stores it or assigns it, as a block's variable rounded {@code 1.555} to {@code 1.56}. Refused before the
	 * call: more digits after the point than the scale keeps, trailing zeros aside, and more before it than
	 * {@code p - s}. A routine's parameter keeps neither, and a {@code FLOAT}'s precision is binary: both go as they are.
	 */
	private void requireWithinDeclaration(Object number, Where where) {
		OracleScalar target = declared();
		Integer precision = target.precision();
		Integer scale = target.scale();
		if (!"NUMBER".equals(target.type()) || target.plsType() != null && !"NUMBER".equals(target.plsType())
				|| precision == null && scale == null) {
			return;
		}
		java.math.BigDecimal value = decimalOf(number);
		if (value == null) {
			return;
		}
		java.math.BigDecimal exact = value.signum() == 0 ? java.math.BigDecimal.ZERO : value.stripTrailingZeros();
		int kept = scale == null ? 0 : scale;
		if (exact.scale() > kept && !target.isInteger()) {
			throw new Refusal.NumberScale(target, number, exact.scale()).exception(where);
		}
		int before = exact.precision() - exact.scale();
		if (precision != null && before > precision - kept) {
			throw new Refusal.NumberPrecision(target, number, before, precision - kept).exception(where);
		}
	}

	/** The decimal {@code number} goes as, a {@code double} by its shortest text, or {@code null} for none. */
	private static java.math.BigDecimal decimalOf(Object number) {
		if (number instanceof java.math.BigDecimal decimal) {
			return decimal;
		}
		if (number instanceof java.math.BigInteger integer) {
			return new java.math.BigDecimal(integer);
		}
		if (number instanceof Long || number instanceof Integer || number instanceof Short || number instanceof Byte) {
			return java.math.BigDecimal.valueOf(((Number) number).longValue());
		}
		if (number instanceof Double d && Double.isFinite(d)) {
			return java.math.BigDecimal.valueOf(d);
		}
		if (number instanceof Float f && Float.isFinite(f)) {
			return new java.math.BigDecimal(Float.toString(f));
		}
		return null;
	}
}
