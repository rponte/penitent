package io.github.rponte.penitent.internal.driver;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

/**
 * An {@code INDEX BY VARCHAR2} of a scalar, a {@code Map<String, V>} (#227, phase 3a), which no driver binds: Oracle
 * documents "You cannot bind an associative array indexed by VARCHAR", and a type a package declares is not one a bind
 * can name. The routine takes a local variable of its type, which the block fills from two lists the driver does bind,
 * {@code DBMS_SQL} tables indexed by integers, the keys in a {@code VARCHAR2A} and the values in the table of their
 * family: an {@code IN OUT} is the input, then the output. Measured on 12.2 and 26ai with drivers 19, 21 and 23, every
 * family, both ways.
 *
 * <pre>{@code
 * DECLARE penitent_0 PKG.NUMBERS; penitent_0k SYS.DBMS_SQL.VARCHAR2A; penitent_0v SYS.DBMS_SQL.NUMBER_TABLE;
 *         penitent_0i PLS_INTEGER; penitent_0x VARCHAR2(32767);
 * BEGIN penitent_0k := ?; penitent_0v := ?; penitent_0i := penitent_0k.FIRST;
 * WHILE penitent_0i IS NOT NULL LOOP
 *   BEGIN penitent_0(penitent_0k(penitent_0i)) := penitent_0v(penitent_0i);
 *   EXCEPTION WHEN VALUE_ERROR THEN RAISE_APPLICATION_ERROR(-20997, 'Penitent: ...'); END;
 *   penitent_0i := penitent_0k.NEXT(penitent_0i); END LOOP;
 * IF penitent_0.COUNT <> penitent_0k.COUNT THEN RAISE_APPLICATION_ERROR(-20997, 'Penitent: ...'); END IF;
 * ? := PKG.F(P_VALUE => penitent_0); END;
 * }</pre>
 *
 * Before the routine runs, the block refuses a key the {@code INDEX BY} does not hold, longer than it declares, in
 * bytes or in characters, which the dictionary does not say, and keys the session's {@code NLS_COMP} and
 * {@code NLS_SORT} make one, as a linguistic, case-insensitive session does to {@code a} and {@code A}: Oracle would
 * keep the last of them, without an error. Its error, {@link #REFUSED}, starts with {@link #MARK}, and the call says it
 * as a refusal of the argument. Read, the block walks the variable with {@code FIRST} and {@code NEXT}, Oracle's order
 * of its keys, into the two lists.
 */
public final class IndexByText implements BlockCarrier {

	/** The error the block raises for a key it refuses. */
	public static final int REFUSED = 20997;

	/** How the block's refusal starts, after {@code ORA-20997: }, which tells it from the routine's own. */
	public static final String MARK = "Penitent: ";

	/** The keys, Oracle's documented table of texts of up to 32,767 bytes. */
	public static final String KEYS = "SYS.DBMS_SQL.VARCHAR2A";

	/** The longest {@code RAW} carried, in bytes: its hexadecimal fits a {@code VARCHAR2A}'s 32,767. */
	public static final int LONGEST_RAW = 16383;

	/**
	 * The longest national text carried, in characters: its UTF-8, up to 3 bytes a UTF-16 unit, in hexadecimal, fits a
	 * {@code VARCHAR2A}'s 32,767 bytes.
	 */
	public static final int LONGEST_NATIONAL = 5461;

	/**
	 * How the values cross, by their family: the {@code DBMS_SQL} table, and the PL/SQL that converts a value of it to
	 * the element and back, where the table is not of the element's own type.
	 */
	public enum Values {
		NUMBERS("NUMBER_TABLE"),
		TEXTS("VARCHAR2A"),
		/** An {@code NVARCHAR2} or an {@code NCHAR}, as its UTF-8 in hexadecimal: a {@code VARCHAR2A} is in the database's set. */
		NATIONAL_TEXTS("VARCHAR2A"),
		/** A {@code RAW}, in hexadecimal: {@code DBMS_SQL} has no table of {@code RAW}. */
		RAWS("VARCHAR2A"),
		DATES("DATE_TABLE"),
		TIMESTAMPS("TIMESTAMP_TABLE"),
		ZONED("TIMESTAMP_WITH_TIME_ZONE_TABLE"),
		LOCAL("TIMESTAMP_WITH_LTZ_TABLE"),
		DAY_TO_SECOND("INTERVAL_DAY_TO_SECOND_TABLE"),
		YEAR_TO_MONTH("INTERVAL_YEAR_TO_MONTH_TABLE"),
		CLOBS("CLOB_TABLE"),
		BLOBS("BLOB_TABLE"),
		DOUBLES("BINARY_DOUBLE_TABLE"),
		FLOATS("BINARY_FLOAT_TABLE"),
		/** A {@code BOOLEAN}, as {@code 1}, {@code 0} or {@code NULL}: 12.2 has no {@code BOOLEAN_TABLE}. */
		FLAGS("NUMBER_TABLE");

		private final String table;

		Values(String table) {
			this.table = table;
		}

		/**
		 * How {@code element}'s values cross, or {@code null} for one phase 3a does not carry: an {@code NCLOB}, whose
		 * {@code CLOB_TABLE} is in the database's set, a {@code LONG}, a {@code LONG RAW}, a {@code ROWID}, a
		 * {@code JSON} and any other; a {@code RAW} longer than 16,383 bytes and a national text longer than 5,461
		 * characters, whose hexadecimal would not fit a {@code VARCHAR2A}'s 32,767 bytes.
		 */
		public static Values of(io.github.rponte.penitent.internal.convert.OracleScalar element) {
			if (element.isBoolean()) {
				return FLAGS;
			}
			if (element.isBinaryFloatingPoint()) {
				return element.isBinaryFloat() ? FLOATS : DOUBLES;
			}
			if (element.isNumber()) {
				return NUMBERS;
			}
			if (element.isClob()) {
				return element.isInNationalSet() ? null : CLOBS;
			}
			if (element.isLong() || element.isLongRaw()) {
				return null;
			}
			if (element.isText()) {
				if (!element.isNationalText()) {
					return TEXTS;
				}
				return element.length() == null || element.length() <= LONGEST_NATIONAL ? NATIONAL_TEXTS : null;
			}
			if (element.isRaw()) {
				return element.length() == null || element.length() <= LONGEST_RAW ? RAWS : null;
			}
			if (element.isDateTime()) {
				String type = element.type().toUpperCase(java.util.Locale.ROOT);
				return type.contains(" LOCAL ") ? LOCAL
						: type.contains(" WITH ") ? ZONED : type.startsWith("TIMESTAMP") ? TIMESTAMPS : DATES;
			}
			if (element.isDayToSecond()) {
				return DAY_TO_SECOND;
			}
			if (element.isYearToMonth()) {
				return YEAR_TO_MONTH;
			}
			return element.isBlob() ? BLOBS : null;
		}

		/** The {@code DBMS_SQL} table, as a bind names it. */
		public String table() {
			return "SYS.DBMS_SQL." + table;
		}

		/**
		 * {@code encoded}, an element as the element's writer gave it, as the table takes it: a {@code BOOLEAN} as
		 * {@code 1} or {@code 0}, a {@code RAW}'s bytes and a national text's UTF-8 in hexadecimal.
		 */
		public Object toTable(Object encoded) {
			if (encoded == null) {
				return null;
			}
			return switch (this) {
				case FLAGS -> encoded instanceof Boolean flag ? (flag ? java.math.BigDecimal.ONE : java.math.BigDecimal.ZERO)
						: encoded;
				case RAWS -> java.util.HexFormat.of().withUpperCase().formatHex((byte[]) encoded);
				case NATIONAL_TEXTS -> java.util.HexFormat.of().withUpperCase()
						.formatHex(encoded.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
				default -> encoded;
			};
		}

		/** {@code raw}, of the table, as the element's reader takes it: the way back of {@link #toTable}. */
		public Object fromTable(Object raw) {
			if (raw == null) {
				return null;
			}
			return switch (this) {
				case FLAGS -> ((Number) raw).intValue() == 1;
				case RAWS -> java.util.HexFormat.of().parseHex((String) raw);
				case NATIONAL_TEXTS -> new String(java.util.HexFormat.of().parseHex((String) raw),
						java.nio.charset.StandardCharsets.UTF_8);
				default -> raw;
			};
		}

		/** {@code value}, of the table, as the element. */
		String in(String value) {
			return switch (this) {
				case FLAGS -> "(" + value + " = 1)";
				case RAWS -> "HEXTORAW(" + value + ")";
				case NATIONAL_TEXTS -> "SYS.UTL_I18N.RAW_TO_NCHAR(HEXTORAW(" + value + "), 'AL32UTF8')";
				default -> value;
			};
		}

		/** {@code element}, as the table holds it. */
		String out(String element) {
			return switch (this) {
				case FLAGS -> "CASE WHEN " + element + " THEN 1 WHEN NOT " + element + " THEN 0 END";
				case RAWS -> "RAWTOHEX(" + element + ")";
				case NATIONAL_TEXTS -> "RAWTOHEX(SYS.UTL_I18N.STRING_TO_RAW(" + element + ", 'AL32UTF8'))";
				default -> element;
			};
		}
	}

	/**
	 * The keys and the values of an {@code INDEX BY VARCHAR2} sent, bound in a row, the keys first; {@code type} its
	 * collection's name, and {@code held} how its values cross, which the mocks write a stub's value by.
	 */
	public record Sent(Object keys, Object values, Object sent, String type, Values held) {

		/** What Java sent, as the call log shows it. */
		@Override
		public String toString() {
			return String.valueOf(sent);
		}
	}

	private final String type;
	private final Values values;
	private final String what;

	/**
	 * @param type the collection's name, as PL/SQL declares a variable of it
	 * @param values how its values cross
	 * @param what the argument and its {@code INDEX BY}, as a refusal names them: {@code P_VALUE of OWNER.PKG.F is
	 *        INDEX BY VARCHAR2(10)}
	 */
	public IndexByText(String type, Values values, String what) {
		this.type = type;
		this.values = values;
		this.what = what;
	}

	public Values values() {
		return values;
	}

	@Override
	public String variableType() {
		return type;
	}

	@Override
	public List<String> declarations(String variable) {
		return List.of(variable + " " + type + ";", variable + "k " + KEYS + ";",
				variable + "v " + values.table() + ";", variable + "i PLS_INTEGER;",
				variable + "x VARCHAR2(32767);");
	}

	@Override
	public int binds() {
		return 2;
	}

	@Override
	public String input(String variable) {
		String key = variable + "k(" + variable + "i)";
		return variable + "k := ?; " + variable + "v := ?; " + variable + "i := " + variable + "k.FIRST; WHILE "
				+ variable + "i IS NOT NULL LOOP BEGIN " + variable + "(" + key + ") := "
				+ values.in(variable + "v(" + variable + "i)") + "; EXCEPTION WHEN VALUE_ERROR THEN"
				+ " RAISE_APPLICATION_ERROR(-" + REFUSED + ", " + literal(MARK + what + ", and the key '") + " || " + key
				+ " || " + literal("' does not fit it: ") + " || SQLERRM); END; " + variable + "i := " + variable
				+ "k.NEXT(" + variable + "i); END LOOP; IF " + variable + ".COUNT <> " + variable + "k.COUNT THEN"
				+ " RAISE_APPLICATION_ERROR(-" + REFUSED + ", " + literal(MARK + what + ": ") + " || " + variable
				+ "k.COUNT || " + literal(" keys sent, ") + " || " + variable + ".COUNT || "
				+ literal(" kept: the session's NLS_COMP and NLS_SORT make some of them one key, as a linguistic,"
						+ " case-insensitive comparison does to 'a' and 'A'; send keys that differ in that comparison,"
						+ " or compare in BINARY")
				+ "); END IF;";
	}

	@Override
	public String output(String variable) {
		return variable + "k.DELETE; " + variable + "v.DELETE; " + variable + "i := 0; " + variable + "x := " + variable
				+ ".FIRST; WHILE " + variable + "x IS NOT NULL LOOP " + variable + "i := " + variable + "i + 1; "
				+ variable + "k(" + variable + "i) := " + variable + "x; " + variable + "v(" + variable + "i) := "
				+ values.out(variable + "(" + variable + "x)") + "; " + variable + "x := " + variable + ".NEXT("
				+ variable + "x); END LOOP; ? := " + variable + "k; ? := " + variable + "v;";
	}

	/** {@code text} as a PL/SQL literal. */
	private static String literal(String text) {
		return "'" + text.replace("'", "''") + "'";
	}

	/** Binds {@code value}, a {@link Sent}: the keys at {@code position}, the values at the next one. */
	@Override
	public void bind(CallableStatement statement, int position, Object value) throws SQLException {
		Sent sent = (Sent) value;
		statement.setObject(position, sent.keys());
		statement.setObject(position + 1, sent.values());
	}

	/** Not used: an {@code INDEX BY} is never {@code NULL} in PL/SQL, and the plan sends an empty one for it. */
	@Override
	public void bindNull(CallableStatement statement, int position) {
		throw new UnsupportedOperationException("the plan sends an empty INDEX BY for null");
	}

	/** Registers the keys at {@code position}, the values at the next one. */
	@Override
	public void registerOut(CallableStatement statement, int position) throws SQLException {
		statement.registerOutParameter(position, Types.ARRAY, KEYS);
		statement.registerOutParameter(position + 1, Types.ARRAY, values.table());
	}
}
