package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;

final class BigDecimalConverter implements BuiltInConverter<BigDecimal> {

	@Override
	public BigDecimal fromDatabase(Object raw) {
		return read(raw);
	}

	/** Also the read path for the other numeric types, which start from here. */
	static BigDecimal read(Object raw) {
		if (raw instanceof BigDecimal b) {
			return b;
		}
		if (raw instanceof Number n) {
			return new BigDecimal(n.toString());
		}
		if (raw instanceof String s) {
			return new BigDecimal(s.strip());
		}
		throw new ScalarCodec.ConversionException("cannot convert " + raw.getClass().getName() + " to BigDecimal");
	}

	/**
	 * The read path of an integer type: a finite {@code Double} or {@code Float}, as a {@code BINARY_DOUBLE} or a
	 * {@code BINARY_FLOAT} arrives, by its exact value, which is whole when the double is. Its shortest decimal, which
	 * {@link #read} keeps for a {@code BigDecimal}, has other last digits beyond 2⁵³: 2⁶⁰ is
	 * {@code 1.152921504606847E18}, which read as {@code 1152921504606847000} (#520). Anything else as {@link #read}.
	 */
	static BigDecimal readWhole(Object raw) {
		if ((raw instanceof Double || raw instanceof Float) && Double.isFinite(((Number) raw).doubleValue())) {
			return new BigDecimal(((Number) raw).doubleValue());
		}
		return read(raw);
	}
}
