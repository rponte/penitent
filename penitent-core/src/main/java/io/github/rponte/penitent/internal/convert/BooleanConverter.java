package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;

/** Boolean through the literals already decided, by {@link PlsqlBoolean} or by the dictionary. */
record BooleanConverter(ValueConversion conversion) implements BuiltInConverter<Boolean> {

	@Override
	public Object toDatabase(Boolean value) {
		// a text, where the type is not known to be a number: a number is encoded with its own literals
		ValueConversion literals = conversion.forText();
		return value ? literals.trueValue() : literals.falseValue();
	}

	/** A text that is neither of the two literals is an error: turning it into false would hide invalid data. */
	@Override
	public Boolean fromDatabase(Object raw) {
		// A real BOOLEAN is what comes back from an anonymous block on 23ai. Comparing it with
		// 'Y' in that case would silently yield false, because "true".equalsIgnoreCase("Y") is false,
		// and a silent false is worse than an error.
		if (raw instanceof Boolean b) {
			return b;
		}
		// with no declared literals, a number can only be 1 or 0: it will never be a Y. Where the type is known, the
		// literals came resolved by it, a PLS_INTEGER's included, which the driver gives as text (#197)
		ValueConversion literals = raw instanceof Number ? conversion.forNumber() : conversion.forText();
		String text = raw instanceof Number
				? new BigDecimal(raw.toString()).stripTrailingZeros().toPlainString()
				: textOf(raw).strip();
		boolean numeric = raw instanceof Number || literals.numeric();
		if (matches(literals.trueValue(), text, numeric)) {
			return true;
		}
		if (matches(literals.falseValue(), text, numeric)) {
			return false;
		}
		throw new ScalarCodec.ConversionException("cannot convert '" + text + "' to boolean: expected '"
				+ literals.trueValue() + "' or '" + literals.falseValue()
				+ "'. Use @PlsqlBoolean to declare other literals.");
	}

	/** A literal against the value read: as numbers for a number's, so that {@code 1.0} is {@code 1}; else as text. */
	private static boolean matches(String literal, String text, boolean numeric) {
		if (literal.equalsIgnoreCase(text)) {
			return true;
		}
		if (!numeric) {
			return false;
		}
		try {
			return new BigDecimal(literal).compareTo(new BigDecimal(text)) == 0;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	/** The text of a flag: a CLOB's or an NCLOB's own, not its object's name (#197). */
	private static String textOf(Object raw) {
		if (raw instanceof java.sql.Clob clob) {
			try {
				return clob.getSubString(1, Math.toIntExact(clob.length()));
			} catch (java.sql.SQLException e) {
				throw new ScalarCodec.ConversionException("cannot read the CLOB of a boolean: " + e.getMessage(), e);
			}
		}
		return raw.toString();
	}
}
