package io.github.rponte.penitent.internal.metadata;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A field's type as exactly as the dictionary gives it, to tell the table or the cursor of a {@code %ROWTYPE} argument
 * by its shape before 18c, where {@code ALL_ARGUMENTS} does not name it (#429). The driver passes a RECORD by position,
 * in the precision of the type it is bound as: a table or a cursor of the same bare types and another precision,
 * scale or length would round a {@code NUMBER}, cut a second's fraction, pad a {@code CHAR} or refuse a value the
 * routine takes, so the fields compare by all of it.
 *
 * <p>Each view spells a type its own way, measured on Oracle 12.2, in AL32UTF8 and WE8DEC:
 * <ul>
 * <li>{@code ALL_TAB_COLUMNS} puts a datetime's precision in the name, {@code TIMESTAMP(6) WITH TIME ZONE},
 * {@code INTERVAL DAY(2) TO SECOND(6)}, and in {@code DATA_PRECISION} and {@code DATA_SCALE};
 * {@code ALL_PLSQL_TYPE_ATTRS} names it {@code TIMESTAMP WITH TZ}, {@code TIMESTAMP WITH LOCAL TZ}, and a
 * {@code FLOAT} {@code REAL}, without its precision.</li>
 * <li>A timestamp's fraction is in {@code ALL_ARGUMENTS}' {@code DATA_PRECISION}, empty for 0, and in the others'
 * scale.</li>
 * <li>A {@code NUMBER}'s scale 0 is empty in {@code ALL_ARGUMENTS}; {@code NUMBER(*,2)} and {@code INTEGER} have an
 * empty precision in {@code ALL_TAB_COLUMNS}, 38 in {@code ALL_ARGUMENTS}.</li>
 * <li>A string's length is {@code CHAR_LENGTH} and {@code CHAR_USED} in {@code ALL_ARGUMENTS} and
 * {@code ALL_TAB_COLUMNS}, {@code LENGTH} and {@code CHAR_USED} in {@code ALL_PLSQL_TYPE_ATTRS}: in its own
 * semantics, whatever the character set.</li>
 * </ul>
 *
 * <p>A {@code NUMBER} without a precision or a scale holds any number, wherever the dictionary says so, measured on
 * 12.2 by assigning 1.23456789 to each field: a cursor's column of {@code INTEGER}, of {@code NUMBER(*,2)} or of an
 * expression, as {@code CAST(x AS NUMBER(10,2))} or {@code SUM(x)}, keeps it whole in the cursor's {@code %ROWTYPE},
 * where the table's {@code %ROWTYPE} rounds it, and the dictionary gives that cursor's column without a precision,
 * the table's with one.
 *
 * <p>Only a {@code FLOAT}'s precision is not known: {@code ALL_PLSQL_TYPE_ATTRS} names a cursor's column of one
 * {@code REAL}, without it, and a {@code FLOAT(10)} there rounds 1.23456789 to 1.235. Such a field {@link Match#MAYBE
 * may be} the other's, which the library does not take for it: bound as the wrong one, a value would lose digits.
 *
 * @param kind      the type, as {@code NUMBER}, {@code TIMESTAMP WITH TIME ZONE}, or an OBJECT's or a collection's
 *                  {@code OWNER.NAME}
 * @param precision a {@code NUMBER}'s or a {@code FLOAT}'s precision, an interval's leading precision
 * @param scale     a {@code NUMBER}'s scale, a timestamp's or an interval's fraction of a second
 * @param length    a string's length, in {@code semantics}, or a {@code RAW}'s, in bytes
 * @param semantics a string's length semantics, {@code B} or {@code C}
 * @param known     whether the dictionary gives all of it: false for a cursor's {@code FLOAT}, whose precision
 *                  {@code ALL_PLSQL_TYPE_ATTRS} does not give
 */
record FieldType(String kind, Integer precision, Integer scale, Integer length, String semantics, boolean known) {

	/** How a field's type compares with another's. */
	enum Match {
		/** The same type, precision, scale and length. */
		SAME,
		/** The same type, of a precision the dictionary does not give for one of them. */
		MAYBE,
		/** Another type, or another precision, scale or length. */
		DIFFERENT;

		/** All of {@code types} with {@code others}, field by field, in order: DIFFERENT if any is, or their count. */
		static Match of(List<FieldType> types, List<FieldType> others) {
			if (types.isEmpty() || types.size() != others.size()) {
				return DIFFERENT;
			}
			Match match = SAME;
			for (int i = 0; i < types.size(); i++) {
				Match field = types.get(i).compare(others.get(i));
				if (field == DIFFERENT) {
					return DIFFERENT;
				}
				if (field == MAYBE) {
					match = MAYBE;
				}
			}
			return match;
		}
	}

	/** A field of an argument, a row of {@code ALL_ARGUMENTS} one level down. */
	static FieldType ofArgument(String dataType, Integer dataLength, Integer precision, Integer scale,
			Integer charLength, String charUsed, String typeOwner, String typeName) {
		if (typeName != null) {
			return named(typeOwner, typeName);
		}
		String kind = kindOf(dataType);
		return switch (family(kind)) {
			// empty for a column of NUMBER, and for a cursor's column of an expression or of INTEGER, which hold any
			// number in the cursor's %ROWTYPE
			case NUMBER -> precision == null && scale == null ? number(kind, null, null)
					: number(kind, precision == null ? 38 : precision, scale == null ? 0 : scale);
			// 13 for a FLOAT(10) through a cursor, as the driver describes it too, 10 through its table
			case FLOAT -> new FieldType(kind, precision, null, null, null, true);
			case STRING -> string(kind, charLength, charUsed);
			case RAW -> new FieldType(kind, null, null, dataLength, null, true);
			// a timestamp's fraction in DATA_PRECISION, empty for 0
			case TIMESTAMP -> new FieldType(kind, null, precision == null ? 0 : precision, null, null, true);
			case INTERVAL -> interval(kind, precision, scale);
			case OTHER -> new FieldType(kind, null, null, null, null, true);
		};
	}

	/** A column of a table or a view, a row of {@code ALL_TAB_COLUMNS}. */
	static FieldType ofColumn(String dataType, String dataTypeOwner, Integer dataLength, Integer precision,
			Integer scale, Integer charLength, String charUsed) {
		if (dataTypeOwner != null) {
			return named(dataTypeOwner, dataType);
		}
		String kind = kindOf(dataType);
		return switch (family(kind)) {
			// NUMBER, without either, holds any number; NUMBER(*,2) and INTEGER have no precision, 38
			case NUMBER -> precision == null && scale == null ? number(kind, null, null)
					: number(kind, precision == null ? 38 : precision, scale == null ? 0 : scale);
			case FLOAT -> new FieldType(kind, precision, null, null, null, true);
			case STRING -> string(kind, charLength, charUsed);
			case RAW -> new FieldType(kind, null, null, dataLength, null, true);
			case TIMESTAMP -> new FieldType(kind, null, scale, null, null, true);
			case INTERVAL -> interval(kind, precision, scale);
			case OTHER -> new FieldType(kind, null, null, null, null, true);
		};
	}

	/** An attribute of a package's RECORD or a cursor's row, a row of {@code ALL_PLSQL_TYPE_ATTRS}. */
	static FieldType ofAttribute(String typeName, String typeOwner, Integer length, Integer precision, Integer scale,
			String charUsed) {
		if (typeOwner != null) {
			return named(typeOwner, typeName);
		}
		String kind = kindOf(typeName);
		return switch (family(kind)) {
			// empty for a cursor's column of an expression, CAST(x AS NUMBER(10,2)) as SUM(x), or of INTEGER, which
			// holds any number in the cursor's %ROWTYPE
			case NUMBER -> precision == null ? number(kind, null, null)
					: number(kind, precision, scale == null ? 0 : scale);
			// a FLOAT is REAL here, without its precision
			case FLOAT -> unknown(kind);
			case STRING -> string(kind, length, charUsed);
			case RAW -> new FieldType(kind, null, null, length, null, true);
			case TIMESTAMP -> new FieldType(kind, null, scale, null, null, true);
			case INTERVAL -> interval(kind, precision, scale);
			case OTHER -> new FieldType(kind, null, null, null, null, true);
		};
	}

	/** How this type compares with {@code other}'s. */
	Match compare(FieldType other) {
		if (!kind.equals(other.kind)) {
			return Match.DIFFERENT;
		}
		if (!known || !other.known) {
			return Match.MAYBE;
		}
		return Objects.equals(precision, other.precision) && Objects.equals(scale, other.scale)
				&& Objects.equals(length, other.length) && Objects.equals(semantics, other.semantics) ? Match.SAME
						: Match.DIFFERENT;
	}

	private enum Family {
		NUMBER, FLOAT, STRING, RAW, TIMESTAMP, INTERVAL, OTHER
	}

	private static Family family(String kind) {
		return switch (kind) {
			case "NUMBER" -> Family.NUMBER;
			case "FLOAT" -> Family.FLOAT;
			case "VARCHAR2", "CHAR", "NVARCHAR2", "NCHAR" -> Family.STRING;
			case "RAW" -> Family.RAW;
			case "TIMESTAMP", "TIMESTAMP WITH TIME ZONE", "TIMESTAMP WITH LOCAL TIME ZONE" -> Family.TIMESTAMP;
			case "INTERVAL DAY TO SECOND", "INTERVAL YEAR TO MONTH" -> Family.INTERVAL;
			default -> Family.OTHER;
		};
	}

	/** The type's name without its precision, in each view's spelling made one. */
	private static String kindOf(String dataType) {
		String bare = dataType == null ? "" : dataType.replaceAll("\\(\\d+\\)", "").replaceAll("\\s+", " ").trim()
				.toUpperCase(Locale.ROOT);
		return switch (bare) {
			case "TIMESTAMP WITH TZ" -> "TIMESTAMP WITH TIME ZONE";
			case "TIMESTAMP WITH LOCAL TZ" -> "TIMESTAMP WITH LOCAL TIME ZONE";
			case "REAL" -> "FLOAT";
			default -> bare;
		};
	}

	private static FieldType named(String owner, String name) {
		return new FieldType(owner + "." + name, null, null, null, null, true);
	}

	/** A {@code NUMBER} of {@code precision} and {@code scale}, or of any number, without either. */
	private static FieldType number(String kind, Integer precision, Integer scale) {
		return new FieldType(kind, precision, scale, null, null, true);
	}

	private static FieldType unknown(String kind) {
		return new FieldType(kind, null, null, null, null, false);
	}

	/** An interval: its leading precision, and a DAY TO SECOND's fraction, which a YEAR TO MONTH has not. */
	private static FieldType interval(String kind, Integer precision, Integer scale) {
		return new FieldType(kind, precision, kind.equals("INTERVAL YEAR TO MONTH") ? null : scale, null, null, true);
	}

	private static FieldType string(String kind, Integer length, String charUsed) {
		// the N types count characters, whatever CHAR_USED says
		String semantics = kind.startsWith("N") ? "C" : charUsed;
		return new FieldType(kind, null, null, length, semantics, true);
	}
}
