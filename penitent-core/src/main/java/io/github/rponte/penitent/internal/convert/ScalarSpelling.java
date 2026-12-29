package io.github.rponte.penitent.internal.convert;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A scalar's Oracle type as a block declares it, spelled as PL/SQL spells it (#602): {@code VARCHAR2(10 CHAR)},
 * {@code NVARCHAR2(5)}, {@code RAW(16)}, {@code NUMBER(10,2)}, {@code PLS_INTEGER}, {@code TIMESTAMP(6) WITH TIME ZONE},
 * {@code INTERVAL DAY(3) TO SECOND(2)}, {@code CLOB}. A block has no dictionary, so its declaration is all that says
 * the type: read into the same {@link OracleScalar} the dictionary gives an attribute, its length and its semantics, a
 * number's precision and scale, an interval's precisions. Any other name is not a scalar's, and is left to be a
 * composite's or a collection's.
 */
public final class ScalarSpelling {

	private ScalarSpelling() {
	}

	/** Texts and {@code RAW}, which take a length: {@code VARCHAR2(10)}, {@code CHAR(3 CHAR)}, {@code RAW(16)}. */
	private static final Set<String> SIZED = Set.of("VARCHAR2", "VARCHAR", "NVARCHAR2", "CHAR", "NCHAR", "RAW");

	/**
	 * The other names PL/SQL's {@code STANDARD} declares for a type above, the same on 12.2, 19c, 21c and 23ai: read
	 * as the type they are, as the dictionary would name it.
	 */
	private static final java.util.Map<String, String> SYNONYMS = java.util.Map.of("STRING", "VARCHAR2",
			"CHARACTER VARYING", "VARCHAR2", "CHAR VARYING", "VARCHAR2", "CHARACTER", "CHAR", "SIMPLE_FLOAT",
			"BINARY_FLOAT", "SIMPLE_DOUBLE", "BINARY_DOUBLE");

	/** A text's or a {@code RAW}'s length, in PL/SQL: from 1 to 32,767. */
	static final int LONGEST = 32_767;

	/** Numbers, which take a precision and a scale: {@code NUMBER(10,2)}, {@code FLOAT(63)}. */
	private static final Set<String> NUMBERS = Set.of("NUMBER", "FLOAT", "DECIMAL", "DEC", "NUMERIC");

	/** What takes nothing in parentheses. */
	private static final Set<String> PLAIN = Set.of("CLOB", "NCLOB", "BLOB", "BINARY_DOUBLE", "BINARY_FLOAT",
			"PLS_INTEGER", "BINARY_INTEGER", "SIMPLE_INTEGER", "INTEGER", "INT", "SMALLINT", "NATURAL", "NATURALN",
			"POSITIVE", "POSITIVEN", "SIGNTYPE", "REAL", "DOUBLE PRECISION", "DATE", "BOOLEAN", "JSON", "LONG",
			"LONG RAW", "ROWID", "UROWID",
			// Oracle's, which Penitent does not carry: named, so that the refusal says so (#490)
			"BFILE");

	private static final Pattern SIZE = Pattern.compile("\\(\\s*(\\d+)\\s*(BYTE|CHAR)?\\s*\\)");

	/**
	 * Digits only: SQL's NUMBER(*,s) is no PL/SQL type, a block that declares one does not compile, with PLS-00201 on
	 * 26ai and PLS-00103 on 12.2, 19c and 21c.
	 */
	private static final Pattern PRECISION_SCALE = Pattern.compile("\\(\\s*(\\d+)\\s*(?:,\\s*(-?\\d+)\\s*)?\\)");

	private static final Pattern TIMESTAMP = Pattern.compile(
			"TIMESTAMP\\s*(?:\\(\\s*(\\d)\\s*\\))?(\\s+WITH\\s+(LOCAL\\s+)?TIME\\s+ZONE)?");

	private static final Pattern DAY_TO_SECOND = Pattern.compile(
			"INTERVAL\\s+DAY\\s*(?:\\(\\s*(\\d)\\s*\\))?\\s+TO\\s+SECOND\\s*(?:\\(\\s*(\\d)\\s*\\))?");

	private static final Pattern YEAR_TO_MONTH = Pattern.compile(
			"INTERVAL\\s+YEAR\\s*(?:\\(\\s*(\\d)\\s*\\))?\\s+TO\\s+MONTH");

	/**
	 * The scalar {@code spelling} declares, or {@code null} if it names no scalar type of Oracle's, as a composite's
	 * name does. Fails with an {@link IllegalArgumentException}, saying why, if it names one in a form PL/SQL does not
	 * take, as {@code VARCHAR2(abc)}.
	 */
	public static OracleScalar of(String spelling) {
		String text = spelling.strip().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
		int open = text.indexOf('(');
		String name = (open < 0 ? text : text.substring(0, open)).strip();
		if (SYNONYMS.containsKey(name)) {
			String type = SYNONYMS.get(name);
			text = type + (open < 0 ? "" : text.substring(open));
			open = open < 0 ? -1 : type.length();
			name = type;
		}
		if (PLAIN.contains(text)) {
			return OracleScalar.of(text);
		}
		if (name.equals("VECTOR")) {
			// with its dimensions and format, or none: a type Penitent does not carry (#490)
			return OracleScalar.of("VECTOR");
		}
		if (SIZED.contains(name)) {
			if (open < 0) {
				return OracleScalar.of(name);
			}
			Matcher size = SIZE.matcher(text.substring(open));
			if (!size.matches()) {
				throw malformed(spelling, name + "(n), " + name + "(n BYTE) or " + name + "(n CHAR)");
			}
			String semantics = size.group(2) == null ? null : size.group(2).substring(0, 1);
			int length = within(spelling, size.group(1), 1, LONGEST, "a length");
			return new OracleScalar(name, null, null, null, length, semantics);
		}
		if (NUMBERS.contains(name)) {
			if (open < 0) {
				return OracleScalar.of(name);
			}
			Matcher precision = PRECISION_SCALE.matcher(text.substring(open));
			if (!precision.matches()) {
				throw malformed(spelling, name + "(p) or " + name + "(p,s)");
			}
			// a NUMBER's precision goes from 1 to 38, a FLOAT's binary precision from 1 to 126, a scale from -84 to
			// 127: Oracle's SQL Language Reference, Data Types
			boolean binary = "FLOAT".equals(name);
			Integer p = within(spelling, precision.group(1), 1, binary ? 126 : 38, "a precision");
			if (binary && precision.group(2) != null) {
				throw malformed(spelling, "FLOAT(p), whose precision is binary, without a scale");
			}
			if (precision.group(2) != null) {
				within(spelling, precision.group(2), -84, 127, "a scale");
			}
			// NUMBER(p) is NUMBER(p,0), an integer; NUMBER alone has no scale
			Integer s = precision.group(2) != null ? Integer.valueOf(precision.group(2))
					: "NUMBER".equals(name) || "DECIMAL".equals(name) || "DEC".equals(name) || "NUMERIC".equals(name)
							? Integer.valueOf(0) : null;
			return new OracleScalar(name, null, p, s);
		}
		if (name.startsWith("TIMESTAMP")) {
			Matcher timestamp = TIMESTAMP.matcher(text);
			if (!timestamp.matches()) {
				throw malformed(spelling, "TIMESTAMP, TIMESTAMP(n), TIMESTAMP(n) WITH TIME ZONE or TIMESTAMP(n) WITH"
						+ " LOCAL TIME ZONE");
			}
			String zone = timestamp.group(2) == null ? "" : timestamp.group(3) == null ? " WITH TIME ZONE"
					: " WITH LOCAL TIME ZONE";
			String fraction = timestamp.group(1) == null ? "" : "(" + timestamp.group(1) + ")";
			return OracleScalar.of("TIMESTAMP" + fraction + zone);
		}
		if (text.startsWith("INTERVAL")) {
			Matcher days = DAY_TO_SECOND.matcher(text);
			if (days.matches()) {
				return new OracleScalar("INTERVAL DAY TO SECOND", null,
						days.group(1) == null ? null : Integer.valueOf(days.group(1)),
						days.group(2) == null ? null : Integer.valueOf(days.group(2)));
			}
			Matcher years = YEAR_TO_MONTH.matcher(text);
			if (years.matches()) {
				return new OracleScalar("INTERVAL YEAR TO MONTH", null,
						years.group(1) == null ? null : Integer.valueOf(years.group(1)), null);
			}
			throw malformed(spelling, "INTERVAL DAY(n) TO SECOND(n) or INTERVAL YEAR(n) TO MONTH");
		}
		if (PLAIN.contains(name)) {
			throw malformed(spelling, name + ", which takes nothing in parentheses");
		}
		return null;
	}

	/** {@code digits}, a part of {@code spelling}, if it goes from {@code low} to {@code high}; a refusal otherwise. */
	private static int within(String spelling, String digits, int low, int high, String what) {
		long value;
		try {
			value = Long.parseLong(digits);
		} catch (NumberFormatException e) {
			value = Long.MAX_VALUE;
		}
		if (value < low || value > high) {
			throw new IllegalArgumentException(spelling + " is not an Oracle type as PL/SQL declares it: " + what
					+ " goes from " + low + " to " + String.format(Locale.ROOT, "%,d", high) + ", not " + digits);
		}
		return (int) value;
	}

	private static IllegalArgumentException malformed(String spelling, String expected) {
		return new IllegalArgumentException(spelling + " is not an Oracle type as PL/SQL spells it: write " + expected);
	}
}
