package io.github.rponte.penitent.internal.convert;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;

/**
 * How a Java boolean crosses one point, a parameter, a return value, a block's bind or {@code :result}, an attribute,
 * an element or a cursor's column: resolved once, by the point's Oracle type and its {@code @PlsqlBoolean}, when the
 * point is described (#457). Before, a raw conversion travelled down to the conversion of each value, and each place
 * that met it decided again whether the point is a text, a number or a {@code BOOLEAN}.
 *
 * <ul>
 * <li>{@link TextFlag}: its literals, {@code Y} and {@code N} by default, written as text and read ignoring case and
 * the blanks around the value, a {@code CLOB}'s included;
 * <li>{@link NumericFlag}: its literals, {@code 1} and {@code 0} by default, compared as numbers, so that {@code 1.0}
 * is {@code 1}; a literal that is not a number cannot make one;
 * <li>{@link NativeBoolean}: PL/SQL's {@code BOOLEAN}, which has no literals; read as {@code 1} or {@code 0} too,
 * where a driver or the call's block hands it back as a number.
 * </ul>
 *
 * <p>Each applies {@code nullAs} to a {@code NULL} read, and reads a {@link Boolean} as it is: a real {@code BOOLEAN}
 * that comes back where a flag was expected, as from a block on 23ai, compared with a literal would be a silent
 * {@code false}. What a driver cannot carry, such as a {@code TABLE OF BOOLEAN} sent with drivers 19 and 21, is the
 * driver's profile's to refuse, not the strategy's.
 */
public sealed interface BooleanStrategy {

	/** What a {@code NULL} read is: {@code null}, {@code false} or {@code true}. */
	NullAs nullAs();

	/** {@code value} as it is written: the text of a {@link TextFlag}, the number of a {@link NumericFlag}, or itself. */
	Object toDatabase(boolean value);

	/** {@code raw}, as the driver gave it and not {@code null}, as a boolean; a value that is neither is refused. */
	boolean fromDatabase(Object raw);

	/**
	 * {@code value}'s literal as a text: a text's or a number's as declared, a {@code BOOLEAN}'s {@code 1} or
	 * {@code 0}; what an attribute and a block's text take, a number's and a {@code BOOLEAN}'s being sent elsewhere as
	 * numbers.
	 */
	String literal(boolean value);

	/** A {@code NULL} read: what {@code nullAs} says, {@code null} by default. */
	default Boolean ofNull() {
		return nullAs() == NullAs.NULL ? null : nullAs() == NullAs.TRUE;
	}

	/** A text's strategy without {@code @PlsqlBoolean}, as most points have: one for them all, made once. */
	TextFlag TEXT = new TextFlag("Y", "N", NullAs.NULL);

	/** A number's without {@code @PlsqlBoolean}. */
	NumericFlag NUMBER = new NumericFlag(BigDecimal.ONE, BigDecimal.ZERO, "1", "0", NullAs.NULL);

	/** A {@code BOOLEAN}'s whose {@code NULL} is {@code null}. */
	NativeBoolean NATIVE = new NativeBoolean(NullAs.NULL);

	/** The strategy of a text, its literals declared by {@code annotation}, or {@code Y} and {@code N}. */
	static TextFlag text(PlsqlBoolean annotation) {
		if (annotation == null) {
			return TEXT;
		}
		return new TextFlag(literal(annotation == null ? "" : annotation.trueValue(), "Y"),
				literal(annotation == null ? "" : annotation.falseValue(), "N"), nullAsOf(annotation));
	}

	/**
	 * The strategy of a number, its literals declared by {@code annotation}, or {@code 1} and {@code 0}. A literal that
	 * is not a number is refused, with {@link #numericLiteralRefusal}'s reason.
	 */
	static NumericFlag number(PlsqlBoolean annotation) {
		if (annotation == null) {
			return NUMBER;
		}
		String shownTrue = literal(annotation == null ? "" : annotation.trueValue(), "1");
		String shownFalse = literal(annotation == null ? "" : annotation.falseValue(), "0");
		return new NumericFlag(numberOf(shownTrue), numberOf(shownFalse), shownTrue, shownFalse, nullAsOf(annotation));
	}

	/** The strategy of PL/SQL's {@code BOOLEAN}: whatever literals {@code annotation} declares, only its nullAs. */
	static NativeBoolean nativeBoolean(PlsqlBoolean annotation) {
		return annotation == null || annotation.nullAs() == NullAs.NULL ? NATIVE : new NativeBoolean(annotation.nullAs());
	}

	/**
	 * The strategy of a point of {@code type}: a {@code BOOLEAN}'s, a number's, or a text's for any other, a type that
	 * takes no boolean having been refused before, by its family (#507).
	 */
	static BooleanStrategy of(OracleScalar type, PlsqlBoolean annotation) {
		if (type.isBoolean()) {
			return nativeBoolean(annotation);
		}
		return type.isNumber() ? number(annotation) : text(annotation);
	}

	/** As {@link #of(OracleScalar, PlsqlBoolean)}, for a type known by its name alone, as a cursor's column. */
	static BooleanStrategy of(String type, PlsqlBoolean annotation) {
		if (OracleScalar.isBoolean(type)) {
			return nativeBoolean(annotation);
		}
		return OracleScalar.isNumber(type) ? number(annotation) : text(annotation);
	}

	/**
	 * Why the literals of {@code annotation} do not fit a number, or {@code null}: one declared that is not a number,
	 * refused when the routine or the type is described, rather than when a value fails to convert (#197).
	 */
	static String numericLiteralRefusal(PlsqlBoolean annotation) {
		if (annotation == null) {
			return null;
		}
		for (String literal : new String[] { annotation.trueValue(), annotation.falseValue() }) {
			if (!literal.isBlank()) {
				try {
					new java.math.BigDecimal(literal.strip());
				} catch (NumberFormatException e) {
					return "the literal '" + literal + "' of @PlsqlBoolean is not a number";
				}
			}
		}
		return null;
	}

	/**
	 * Why a literal of {@code annotation} has blanks it cannot have, or {@code null} (#554): around it, which a
	 * {@code CHAR} does not need, since Oracle pads it on writing and a value read is compared without its blanks;
	 * or blanks only, which {@code ""} would be taken for, keeping the type's own literals. Refused when the routine,
	 * the type or the block is described, as on every point, rather than failing on the call or never reading back.
	 */
	static String blanksRefusal(PlsqlBoolean annotation) {
		if (annotation == null) {
			return null;
		}
		for (String literal : new String[] { annotation.trueValue(), annotation.falseValue() }) {
			if (literal.isEmpty()) {
				continue;
			}
			if (literal.isBlank()) {
				return "the literal '" + literal + "' of @PlsqlBoolean is blanks only: \"\" keeps the type's own"
						+ " literals, and a flag stored as blanks takes a converter, with @PlsqlConvert";
			}
			if (!literal.strip().equals(literal)) {
				return "the literal '" + literal + "' of @PlsqlBoolean has blanks around it: declare it without them,"
						+ " as '" + literal.strip() + "': Oracle pads a CHAR, and a value read is compared without its"
						+ " blanks";
			}
		}
		return null;
	}

	/**
	 * Whether {@code annotation} declares a literal, either: {@code nullAs} alone declares none, and a block's
	 * {@code Boolean} then stays PL/SQL's {@code BOOLEAN} (#553).
	 */
	static boolean declaresLiterals(PlsqlBoolean annotation) {
		return annotation != null && (!annotation.trueValue().isBlank() || !annotation.falseValue().isBlank());
	}

	private static String literal(String declared, String byDefault) {
		return declared.isBlank() ? byDefault : declared;
	}

	private static NullAs nullAsOf(PlsqlBoolean annotation) {
		return annotation == null ? NullAs.NULL : annotation.nullAs();
	}

	private static BigDecimal numberOf(String literal) {
		try {
			return new BigDecimal(literal.strip());
		} catch (NumberFormatException e) {
			throw new ScalarCodec.ConversionException("the literal '" + literal + "' of @PlsqlBoolean is not a number",
					e);
		}
	}

	/** A text's literals, written as they are and read ignoring case and the blanks around the value. */
	record TextFlag(String trueValue, String falseValue, NullAs nullAs) implements BooleanStrategy {

		@Override
		public Object toDatabase(boolean value) {
			return value ? trueValue : falseValue;
		}

		@Override
		public String literal(boolean value) {
			return value ? trueValue : falseValue;
		}

		@Override
		public boolean fromDatabase(Object raw) {
			if (raw instanceof Boolean b) {
				return b;
			}
			String text = textOf(raw);
			if (trueValue.equalsIgnoreCase(text)) {
				return true;
			}
			if (falseValue.equalsIgnoreCase(text)) {
				return false;
			}
			throw refused(text, trueValue, falseValue);
		}
	}

	/** A number's literals, compared as numbers; {@code shownTrue} and {@code shownFalse} as declared, for messages. */
	record NumericFlag(BigDecimal trueValue, BigDecimal falseValue, String shownTrue, String shownFalse, NullAs nullAs)
			implements BooleanStrategy {

		@Override
		public Object toDatabase(boolean value) {
			return value ? trueValue : falseValue;
		}

		@Override
		public String literal(boolean value) {
			return value ? shownTrue : shownFalse;
		}

		@Override
		public boolean fromDatabase(Object raw) {
			if (raw instanceof Boolean b) {
				return b;
			}
			return compared(raw, trueValue, falseValue, shownTrue, shownFalse);
		}
	}

	/** PL/SQL's {@code BOOLEAN}, read as itself, or as {@code 1} or {@code 0} where it comes back as a number. */
	record NativeBoolean(NullAs nullAs) implements BooleanStrategy {

		@Override
		public Object toDatabase(boolean value) {
			return value;
		}

		@Override
		public String literal(boolean value) {
			return value ? "1" : "0";
		}

		@Override
		public boolean fromDatabase(Object raw) {
			if (raw instanceof Boolean b) {
				return b;
			}
			return compared(raw, BigDecimal.ONE, BigDecimal.ZERO, "1", "0");
		}
	}

	/** {@code raw}, a number or the text of one, against two numbers; anything else refused, naming them. */
	private static boolean compared(Object raw, BigDecimal trueValue, BigDecimal falseValue, String shownTrue,
			String shownFalse) {
		String text = raw instanceof Number ? new BigDecimal(raw.toString()).stripTrailingZeros().toPlainString()
				: textOf(raw);
		BigDecimal number;
		try {
			number = new BigDecimal(text);
		} catch (NumberFormatException e) {
			throw refused(text, shownTrue, shownFalse);
		}
		if (number.compareTo(trueValue) == 0) {
			return true;
		}
		if (number.compareTo(falseValue) == 0) {
			return false;
		}
		throw refused(text, shownTrue, shownFalse);
	}

	/** The text of a flag, without the blanks around it: a CLOB's or an NCLOB's own, not its object's name (#197). */
	private static String textOf(Object raw) {
		if (raw instanceof java.sql.Clob clob) {
			try {
				return clob.getSubString(1, Math.toIntExact(clob.length())).strip();
			} catch (java.sql.SQLException e) {
				throw new ScalarCodec.ConversionException("cannot read the CLOB of a boolean: " + e.getMessage(), e);
			}
		}
		return raw.toString().strip();
	}

	/** A text that is neither of the two literals is an error: turning it into false would hide invalid data. */
	private static ScalarCodec.ConversionException refused(String text, String trueValue, String falseValue) {
		return new ScalarCodec.ConversionException("cannot convert '" + text + "' to boolean: expected '" + trueValue
				+ "' or '" + falseValue + "'. Use @PlsqlBoolean to declare other literals.");
	}
}
