package io.github.rponte.penitent.internal.convert;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.Set;

/**
 * The Oracle type a scalar value goes to, as the dictionary spells it: a parameter's {@code DATA_TYPE} and
 * {@code PLS_TYPE}, an attribute's type with its precision and scale, a collection's element type. What
 * {@link TextConversions} decides by, so that every path a value takes follows the same rules (#199).
 *
 * <p>The dictionary spells one type in several ways: a {@code PLS_INTEGER} parameter is {@code BINARY_INTEGER}, its
 * {@code PLS_TYPE} {@code PLS_INTEGER}; an {@code INTEGER} parameter is a {@code NUMBER}, told apart by its
 * {@code PLS_TYPE} only; a RECORD's field is {@code PL/SQL PLS INTEGER}; an object's attribute {@code INTEGER}, or a
 * {@code NUMBER} of scale 0. Measured the same on 23ai and 19c.
 *
 * @param type the type, as {@code NUMBER}, {@code VARCHAR2} or {@code TIMESTAMP(6) WITH TIME ZONE}
 * @param plsType a parameter's {@code PLS_TYPE}, or {@code null}
 * @param precision a number's precision, or {@code null}
 * @param scale a number's scale, or {@code null}
 * @param length a text's or a {@code RAW}'s declared length, in {@code charUsed}'s semantics, or {@code null} where the
 *        dictionary does not give it, as for a parameter, which PL/SQL does not constrain (#431)
 * @param charUsed a text's length semantics, {@code B} for bytes or {@code C} for characters, or {@code null}
 */
public record OracleScalar(String type, String plsType, Integer precision, Integer scale, Integer length,
		String charUsed) implements OracleTypeDescription {

	/** Without a declared length, as a parameter, a return value or a collection's element has. */
	public OracleScalar(String type, String plsType, Integer precision, Integer scale) {
		this(type, plsType, precision, scale, null, null);
	}

	private static final Set<String> INTEGERS = Set.of("BINARY_INTEGER", "PLS_INTEGER", "INTEGER", "INT", "SMALLINT",
			"NATURAL", "NATURALN", "POSITIVE", "POSITIVEN", "SIGNTYPE", "SIMPLE_INTEGER", "PL/SQL PLS INTEGER",
			"PL/SQL BINARY INTEGER");

	private static final Set<String> NUMBERS = Set.of("NUMBER", "FLOAT", "BINARY_DOUBLE", "BINARY_FLOAT", "REAL",
			"DOUBLE PRECISION", "DECIMAL", "DEC", "NUMERIC");

	private static final Set<String> TEXTS = Set.of("VARCHAR2", "VARCHAR", "CHAR", "NCHAR", "NVARCHAR2", "CLOB", "NCLOB",
			"LONG", "CHARACTER",
			// as the dictionary names a field of a package's RECORD or the element of its collection (#124)
			"PL/SQL LONG");

	public static OracleScalar of(String type) {
		return new OracleScalar(type, null, null, null);
	}

	/** A precision, as each of {@code INTERVAL DAY(3) TO SECOND(2)}'s. */
	private static final Pattern PRECISION = Pattern.compile("\\([^)]*\\)");

	private static final Pattern BLANKS = Pattern.compile(" +");

	/**
	 * The type without its precisions, its runs of blanks as one. Every check of the type reads it, several per call:
	 * a type with neither, as most of the dictionary's are, is its own base, with nothing compiled nor allocated, an
	 * upper-case text being its own {@code toUpperCase}; compiling a regex on each check was most of what a call
	 * allocated (#236).
	 */
	private String base() {
		return baseOf(type);
	}

	/**
	 * Whether {@code type}, a type's name alone, is PL/SQL's {@code BOOLEAN}: the one test of the library, without a
	 * scalar made for it, as a call asks it several times (#457).
	 */
	public static boolean isBoolean(String type) {
		String base = baseOf(type);
		return base.equals("BOOLEAN") || base.equals("PL/SQL BOOLEAN");
	}

	/** Whether {@code type}, a type's name alone, is a number, as {@link #isNumber()} tells it from the name (#457). */
	public static boolean isNumber(String type) {
		String base = baseOf(type);
		return INTEGERS.contains(base) || NUMBERS.contains(base);
	}

	private static String baseOf(String type) {
		String upper = type == null ? "" : type.toUpperCase(Locale.ROOT);
		if (upper.indexOf('(') < 0 && upper.indexOf("  ") < 0) {
			return upper.trim();
		}
		return BLANKS.matcher(PRECISION.matcher(upper).replaceAll("")).replaceAll(" ").trim();
	}

	/** An {@code INTERVAL DAY TO SECOND}, or {@code INTERVALDS}, as a cursor's metadata names it. */
	public boolean isDayToSecond() {
		return base().equals("INTERVAL DAY TO SECOND") || base().equals("INTERVALDS");
	}

	/** An {@code INTERVAL YEAR TO MONTH}, or {@code INTERVALYM}, as a cursor's metadata names it. */
	public boolean isYearToMonth() {
		return base().equals("INTERVAL YEAR TO MONTH") || base().equals("INTERVALYM");
	}

	public boolean isBlob() {
		return base().equals("BLOB");
	}

	/** Oracle's {@code JSON} type, from 21c on. */
	public boolean isJson() {
		return base().equals("JSON");
	}

	/** A {@code CLOB} or an {@code NCLOB}, which a {@code java.sql.Clob} goes to. */
	public boolean isClob() {
		return base().equals("CLOB") || base().equals("NCLOB");
	}

	public boolean isRowid() {
		return base().endsWith("ROWID");
	}

	/** An interval's leading precision, of its days or its years: 2 when the type declares none, as Oracle's default. */
	public int leadingPrecision() {
		return precision == null ? 2 : precision;
	}

	/** An {@code INTERVAL DAY TO SECOND}'s fractional seconds precision: 6 when it declares none, as Oracle's default. */
	public int fractionalPrecision() {
		return scale == null ? 6 : scale;
	}

	/** A whole number: a PL/SQL integer, an {@code INTEGER}, or a {@code NUMBER} of scale 0. */
	public boolean isInteger() {
		return INTEGERS.contains(base()) || (plsType != null && INTEGERS.contains(plsType))
				|| ("NUMBER".equals(base()) && scale != null && scale == 0);
	}

	public boolean isNumber() {
		return isInteger() || NUMBERS.contains(base());
	}

	public boolean isText() {
		return TEXTS.contains(base());
	}

	/** {@code DATE}, or any {@code TIMESTAMP}. */
	public boolean isDateTime() {
		return base().equals("DATE") || base().startsWith("TIMESTAMP");
	}

	public boolean isRaw() {
		return base().equals("RAW") || isLongRaw();
	}

	/** A {@code LONG}, as a parameter's or a column's type, or as a package type's {@code PL/SQL LONG}. */
	public boolean isLong() {
		return base().equals("LONG") || base().equals("PL/SQL LONG");
	}

	/** A {@code LONG RAW}, as a parameter's or a column's type, or as a package type's {@code PL/SQL LONG RAW}. */
	public boolean isLongRaw() {
		return base().equals("LONG RAW") || base().equals("PL/SQL LONG RAW");
	}

	public boolean isBoolean() {
		return isBoolean(type);
	}

	/**
	 * A scalar Penitent converts a Java value to and from: a text, a number, a date or a time, an interval, a
	 * {@code RAW}, a {@code BLOB}, a {@code BOOLEAN}, a {@code ROWID}; not an OBJECT, a collection, a cursor, a
	 * {@code JSON} or a type of its own (#206).
	 */
	public boolean isSimple() {
		String base = base();
		return isText() || isNumber() || isDateTime() || isRaw() || isBoolean() || isDayToSecond() || isYearToMonth()
				|| base.equals("BLOB") || base.equals("ROWID") || base.equals("UROWID");
	}

	/** The Java type a value of this type is carried as, for a message: {@code String} for a {@code VARCHAR2}. */
	public String javaTypeFor() {
		if (isText() || base().endsWith("ROWID")) {
			return "String";
		}
		if (isNumber()) {
			return "BigDecimal";
		}
		if (isDayToSecond()) {
			return "Duration";
		}
		if (isYearToMonth()) {
			return "Period";
		}
		if (base().equals("DATE")) {
			return "LocalDate";
		}
		if (isDateTime()) {
			return base().contains(" WITH ") ? "OffsetDateTime" : "LocalDateTime";
		}
		if (isBoolean()) {
			return "Boolean";
		}
		return "byte[]";
	}

	/**
	 * The Java types to declare for a value of this type, the usual one first, for a refusal of {@code Object} (#441):
	 * {@code LocalDateTime} and {@code LocalDate} for a {@code DATE}. A type that is not {@linkplain #isSimple simple}
	 * gets {@link #javaTypeFor}'s.
	 */
	public List<String> javaTypesToDeclare() {
		String base = base();
		if (base.equals("BINARY_FLOAT")) {
			return List.of("Float");
		}
		if (base.equals("BINARY_DOUBLE")) {
			return List.of("Double");
		}
		if (INTEGERS.contains(base) || (plsType != null && INTEGERS.contains(plsType))) {
			return List.of("Integer", "Long");
		}
		if (isNumber()) {
			return List.of("BigDecimal", "Long", "Integer");
		}
		if (base.equals("DATE")) {
			return List.of("LocalDateTime", "LocalDate");
		}
		if (isDateTime()) {
			return base.contains(" WITH ") ? List.of("OffsetDateTime", "ZonedDateTime", "Instant")
					: List.of("LocalDateTime");
		}
		if (isBoolean()) {
			return List.of("Boolean");
		}
		return List.of(javaTypeFor());
	}

	/** {@link #javaTypesToDeclare}, as a message says them: {@code LocalDateTime or LocalDate}. */
	public static String either(List<String> types) {
		return types.size() == 1 ? types.get(0)
				: String.join(", ", types.subList(0, types.size() - 1)) + " or " + types.get(types.size() - 1);
	}

	/** A {@code BINARY_FLOAT}, binary floating point of single precision, as Java's {@code float}. */
	public boolean isBinaryFloat() {
		return base().equals("BINARY_FLOAT");
	}

	public boolean isBinaryFloatingPoint() {
		return base().equals("BINARY_DOUBLE") || base().equals("BINARY_FLOAT");
	}

	/** As a message names it: {@code PLS_INTEGER} for a parameter or a field, {@code NUMBER(5,0)} for a column. */
	public String shown() {
		// an integer's PLS_TYPE names it, PLS_INTEGER for a BINARY_INTEGER; an NVARCHAR2's, VARCHAR2, would not
		if (plsType != null && !plsType.equals(type) && INTEGERS.contains(plsType)) {
			return plsType;
		}
		String base = base();
		if (base.equals("PL/SQL PLS INTEGER")) {
			return "PLS_INTEGER";
		}
		if (base.equals("PL/SQL BINARY INTEGER")) {
			return "BINARY_INTEGER";
		}
		// as a package's type spells them, and a parameter's before 23ai: a BOOLEAN is one on every version
		if (base.equals("PL/SQL LONG") || base.equals("PL/SQL LONG RAW") || base.equals("PL/SQL BOOLEAN")) {
			return base.substring("PL/SQL ".length());
		}
		if (isDayToSecond()) {
			return "INTERVAL DAY(" + leadingPrecision() + ") TO SECOND(" + fractionalPrecision() + ")";
		}
		if (isYearToMonth()) {
			return "INTERVAL YEAR(" + leadingPrecision() + ") TO MONTH";
		}
		if (base.equals("NUMBER") && precision != null) {
			return "NUMBER(" + precision + "," + (scale == null ? 0 : scale) + ")";
		}
		return type;
	}

	private static final Set<String> SIZED = Set.of("VARCHAR2", "VARCHAR", "CHAR", "CHARACTER", "NCHAR", "NVARCHAR2",
			"RAW");

	/**
	 * A type declared with a length a value must fit: a {@code VARCHAR2}, a {@code CHAR}, their national forms, a
	 * {@code RAW}; not a {@code CLOB}, an {@code NCLOB} or a {@code LONG}, whose length the dictionary gives as 0 or not
	 * at all (#431).
	 */
	public boolean isSized() {
		return SIZED.contains(base());
	}

	/** A national text, {@code NVARCHAR2} or {@code NCHAR}, whose length counts characters whatever is declared. */
	public boolean isNationalText() {
		return base().equals("NVARCHAR2") || base().equals("NCHAR");
	}

	/**
	 * A text that goes in the national character set, which Oracle allows only in Unicode: an {@code NVARCHAR2}, an
	 * {@code NCHAR} or an {@code NCLOB} (#460).
	 */
	public boolean isInNationalSet() {
		return isNationalText() || base().equals("NCLOB");
	}

	/**
	 * As its declaration spells it, with its length and semantics: {@code VARCHAR2(10 CHAR)}, {@code CHAR(5 BYTE)},
	 * {@code NVARCHAR2(5)}, {@code RAW(4)}; with its article. {@link #withArticle()} without a length.
	 */
	public String declaredWithArticle() {
		if (length == null || !isSized()) {
			return withArticle();
		}
		String semantics = isText() && !isNationalText() ? ("C".equals(charUsed) ? " CHAR" : " BYTE") : "";
		String declared = base() + "(" + length + semantics + ")";
		return articled(declared);
	}

	/** {@link #shown()} with its article: "a NUMBER", "an INTEGER", "an NVARCHAR2". */
	public String withArticle() {
		return articled(shown());
	}

	private static String articled(String shown) {
		char first = shown.isEmpty() ? 'X' : shown.charAt(0);
		boolean vowel = "AEIOU".indexOf(first) >= 0;
		boolean spelled = first == 'N' && shown.length() > 1 && "AEIOU".indexOf(shown.charAt(1)) < 0;
		return (vowel || spelled ? "an " : "a ") + shown;
	}
}
