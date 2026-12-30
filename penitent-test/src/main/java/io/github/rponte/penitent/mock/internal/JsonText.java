package io.github.rponte.penitent.mock.internal;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * JSON written by the library itself, in PL/SQL, rather than by the database's JSON generation functions (#343):
 * {@code RETURNING CLOB} exists in them from Oracle 18c on, {@code JSON_OBJECT_T.put} fails for a {@code CLOB} over
 * 32,767 characters, and a date from 1 to 99 BC put into JSON kills the server process on 12.2 and 18c. A scalar is
 * written as the text {@code JSON_ARRAY} writes it from 23ai on, byte for byte, measured on 26ai with the session under
 * other NLS too, and on 19c and 21c, where {@code JSON_ARRAY} writes {@code U+2028} and {@code U+2029} as themselves,
 * and, on 21c, a time zone named by its region as UTC (see {@code JsonTextTest}), so that a recording and the message
 * of a failed {@code verify} are the same on every version:
 * <ul>
 * <li>text with {@code \}, {@code "}, every control character, {@code DEL}, {@code U+2028} and {@code U+2029}
 * escaped, as {@code \b}, {@code \t}, {@code \n}, {@code \f}, {@code \r} or <code>&#92;u00XX</code>, into a
 * {@code CLOB}, so that no length overflows;</li>
 * <li>a number as itself, but in scientific notation beyond 40 digits before or after the point;</li>
 * <li>a date, a timestamp and a time zone in ISO 8601, a year BC with its sign; a fraction with 6 digits, or 9 when
 * the last 3 are not zeros, and none when it is zero, but for a time zone, which always has one; an offset of zero as
 * {@code Z};</li>
 * <li>an interval in ISO 8601, {@code P1DT2H3M4.500000S}, {@code -P3M}, {@code P0D} or {@code P0Y} for zero;</li>
 * <li>bytes as their hexadecimal digits, in pieces, so that a {@code RAW} of 32,767 bytes fits;</li>
 * <li>a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT} by {@code JSON_ARRAY} itself, into a {@code VARCHAR2}, where it
 * takes them, from 19c on, as {@code "Nan"}, {@code "Inf"} or {@code "-Inf"} for those that are not finite; where it
 * does not, on 12.2, by the library, with the fewest digits that read back as the same value, which, for about one in
 * fifty doubles, and for a float beyond 9 digits, are not the digits {@code JSON_ARRAY} would choose, but the same
 * value.</li>
 * </ul>
 * Every number and date is written with fixed formats or an explicit NLS: the mocked body runs in the application's
 * session, whose NLS the library does not choose (#253).
 */
final class JsonText {

	/** A PL/SQL function the written code calls, declared where that code is, once, with those it calls. */
	enum Function {

		QUOTED("""
				  FUNCTION l_penitent_quoted(p_value CLOB) RETURN CLOB IS
				    l_text      CLOB;
				    l_separator VARCHAR2(8 CHAR);
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_text := REPLACE(REPLACE(p_value, '\\', '\\\\'), '"', '\\"');
				    FOR l_code IN 0 .. 31 LOOP
				      IF DBMS_LOB.INSTR(l_text, CHR(l_code)) > 0 THEN
				        l_text := REPLACE(l_text, CHR(l_code), CASE l_code WHEN 8 THEN '\\b' WHEN 9 THEN '\\t'
				          WHEN 10 THEN '\\n' WHEN 12 THEN '\\f' WHEN 13 THEN '\\r' ELSE '\\u00' || TO_CHAR(l_code, 'FM0X') END);
				      END IF;
				    END LOOP;
				    IF DBMS_LOB.INSTR(l_text, CHR(127)) > 0 THEN
				      l_text := REPLACE(l_text, CHR(127), '\\u007F');
				    END IF;
				    -- U+2028 and U+2029, where the database's character set holds them: in another, UNISTR gives a
				    -- replacement character, which the text may hold as itself
				    FOR l_code IN 8232 .. 8233 LOOP
				      l_separator := TO_CHAR(UNISTR('\\' || TO_CHAR(l_code, 'FM0XXX')));
				      IF ASCIISTR(l_separator) = '\\' || TO_CHAR(l_code, 'FM0XXX')
				          AND DBMS_LOB.INSTR(l_text, l_separator) > 0 THEN
				        l_text := REPLACE(l_text, l_separator, '\\u' || TO_CHAR(l_code, 'FM0XXX'));
				      END IF;
				    END LOOP;
				    RETURN '"' || l_text || '"';
				  END l_penitent_quoted;
				"""),

		NUMBER("""
				  FUNCTION l_penitent_number(p_value NUMBER) RETURN VARCHAR2 IS
				    l_text     VARCHAR2(100);
				    l_sign     VARCHAR2(1);
				    l_point    PLS_INTEGER;
				    l_whole    VARCHAR2(100);
				    l_all      VARCHAR2(100);
				    l_digits   VARCHAR2(100);
				    l_exponent PLS_INTEGER;
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_text := TO_CHAR(p_value, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''');
				    IF INSTR(l_text, 'E') > 0 THEN
				      RETURN l_text;
				    END IF;
				    IF SUBSTR(l_text, 1, 1) = '-' THEN
				      l_sign := '-';
				      l_text := SUBSTR(l_text, 2);
				    END IF;
				    l_point := INSTR(l_text, '.');
				    l_whole := CASE WHEN l_point = 0 THEN l_text ELSE SUBSTR(l_text, 1, l_point - 1) END;
				    IF NVL(LENGTH(l_whole), 0) <= 40 AND (l_point = 0 OR LENGTH(l_text) - l_point <= 40) THEN
				      RETURN l_sign || CASE WHEN l_point = 1 THEN '0' END || l_text;
				    END IF;
				    l_all := REPLACE(l_text, '.');
				    l_digits := LTRIM(l_all, '0');
				    l_exponent := NVL(LENGTH(l_whole), 0) - 1 - (LENGTH(l_all) - LENGTH(l_digits));
				    l_digits := RTRIM(l_digits, '0');
				    RETURN l_sign || SUBSTR(l_digits, 1, 1) || CASE WHEN LENGTH(l_digits) > 1 THEN '.' || SUBSTR(l_digits, 2) END
				      || 'E' || CASE WHEN l_exponent < 0 THEN '-' ELSE '+' END || ABS(l_exponent);
				  END l_penitent_number;
				"""),

		DECIMAL("""
				  FUNCTION l_penitent_decimal(p_negative BOOLEAN, p_digits VARCHAR2, p_exponent PLS_INTEGER) RETURN VARCHAR2 IS
				    l_count PLS_INTEGER := LENGTH(p_digits);
				    l_sign  VARCHAR2(1);
				  BEGIN
				    IF p_negative THEN
				      l_sign := '-';
				    END IF;
				    IF p_exponent >= 0 AND p_exponent + 1 <= 40 AND l_count - p_exponent - 1 <= 40 THEN
				      RETURN l_sign || CASE WHEN l_count <= p_exponent + 1 THEN RPAD(p_digits, p_exponent + 1, '0')
				        ELSE SUBSTR(p_digits, 1, p_exponent + 1) || '.' || SUBSTR(p_digits, p_exponent + 2) END;
				    END IF;
				    IF p_exponent < 0 AND l_count - p_exponent - 1 <= 40 THEN
				      RETURN l_sign || '0.' || RPAD('0', - p_exponent - 1, '0') || p_digits;
				    END IF;
				    RETURN l_sign || SUBSTR(p_digits, 1, 1) || CASE WHEN l_count > 1 THEN '.' || SUBSTR(p_digits, 2) END
				      || 'E' || CASE WHEN p_exponent < 0 THEN '-' ELSE '+' END || ABS(p_exponent);
				  END l_penitent_decimal;
				"""),

		DOUBLE(binary("double", "BINARY_DOUBLE", 17), DECIMAL),

		FLOAT(binary("float", "BINARY_FLOAT", 9), DECIMAL),

		FRACTION("""
				  FUNCTION l_penitent_fraction(p_digits VARCHAR2) RETURN VARCHAR2 IS
				  BEGIN
				    RETURN CASE WHEN LTRIM(p_digits, '0') IS NULL THEN NULL
				      WHEN SUBSTR(p_digits, 7) = '000' THEN '.' || SUBSTR(p_digits, 1, 6) ELSE '.' || p_digits END;
				  END l_penitent_fraction;
				"""),

		DATE("""
				  FUNCTION l_penitent_date(p_value DATE) RETURN VARCHAR2 IS
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    RETURN '"' || LTRIM(TO_CHAR(p_value, 'SYYYY-MM-DD"T"HH24:MI:SS')) || '"';
				  END l_penitent_date;
				"""),

		TIMESTAMP("""
				  FUNCTION l_penitent_timestamp(p_value TIMESTAMP_UNCONSTRAINED) RETURN VARCHAR2 IS
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    RETURN '"' || LTRIM(TO_CHAR(p_value, 'SYYYY-MM-DD"T"HH24:MI:SS'))
				      || l_penitent_fraction(TO_CHAR(p_value, 'FF9')) || '"';
				  END l_penitent_timestamp;
				""", FRACTION),

		TIME_ZONE("""
				  FUNCTION l_penitent_time_zone(p_value TIMESTAMP_TZ_UNCONSTRAINED) RETURN VARCHAR2 IS
				    l_offset VARCHAR2(6);
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_offset := TO_CHAR(p_value, 'TZH:TZM');
				    RETURN '"' || LTRIM(TO_CHAR(p_value, 'SYYYY-MM-DD"T"HH24:MI:SS'))
				      || NVL(l_penitent_fraction(TO_CHAR(p_value, 'FF9')), '.000000')
				      || CASE WHEN l_offset = '+00:00' THEN 'Z' ELSE l_offset END || '"';
				  END l_penitent_time_zone;
				""", FRACTION),

		DAY_TO_SECOND("""
				  FUNCTION l_penitent_day_to_second(p_value DSINTERVAL_UNCONSTRAINED) RETURN VARCHAR2 IS
				    l_day    NUMBER;
				    l_hour   NUMBER;
				    l_minute NUMBER;
				    l_second NUMBER;
				    l_time   VARCHAR2(100);
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_day := ABS(EXTRACT(DAY FROM p_value));
				    l_hour := ABS(EXTRACT(HOUR FROM p_value));
				    l_minute := ABS(EXTRACT(MINUTE FROM p_value));
				    l_second := ABS(EXTRACT(SECOND FROM p_value));
				    l_time := CASE WHEN l_hour > 0 THEN TO_CHAR(l_hour) || 'H' END
				      || CASE WHEN l_minute > 0 THEN TO_CHAR(l_minute) || 'M' END
				      || CASE WHEN l_second > 0 THEN TO_CHAR(TRUNC(l_second))
				        || l_penitent_fraction(LPAD(TO_CHAR((l_second - TRUNC(l_second)) * 1000000000), 9, '0')) || 'S' END;
				    IF l_day = 0 AND l_time IS NULL THEN
				      RETURN '"P0D"';
				    END IF;
				    RETURN '"' || CASE WHEN p_value < INTERVAL '0' SECOND THEN '-' END || 'P'
				      || CASE WHEN l_day > 0 THEN TO_CHAR(l_day) || 'D' END || CASE WHEN l_time IS NOT NULL THEN 'T' || l_time END
				      || '"';
				  END l_penitent_day_to_second;
				""", FRACTION),

		YEAR_TO_MONTH("""
				  FUNCTION l_penitent_year_to_month(p_value YMINTERVAL_UNCONSTRAINED) RETURN VARCHAR2 IS
				    l_year  NUMBER;
				    l_month NUMBER;
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_year := ABS(EXTRACT(YEAR FROM p_value));
				    l_month := ABS(EXTRACT(MONTH FROM p_value));
				    IF l_year = 0 AND l_month = 0 THEN
				      RETURN '"P0Y"';
				    END IF;
				    RETURN '"' || CASE WHEN p_value < INTERVAL '0' MONTH THEN '-' END || 'P'
				      || CASE WHEN l_year > 0 THEN TO_CHAR(l_year) || 'Y' END
				      || CASE WHEN l_month > 0 THEN TO_CHAR(l_month) || 'M' END || '"';
				  END l_penitent_year_to_month;
				"""),

		RAW("""
				  FUNCTION l_penitent_raw(p_value RAW) RETURN CLOB IS
				    l_hex CLOB;
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_hex := '"';
				    FOR l_piece IN 0 .. CEIL(UTL_RAW.LENGTH(p_value) / 8000) - 1 LOOP
				      l_hex := l_hex || RAWTOHEX(UTL_RAW.SUBSTR(p_value, l_piece * 8000 + 1,
				        LEAST(8000, UTL_RAW.LENGTH(p_value) - l_piece * 8000)));
				    END LOOP;
				    RETURN l_hex || '"';
				  END l_penitent_raw;
				"""),

		BLOB("""
				  FUNCTION l_penitent_blob(p_value BLOB) RETURN CLOB IS
				    l_hex CLOB;
				  BEGIN
				    IF p_value IS NULL THEN
				      RETURN 'null';
				    END IF;
				    l_hex := '"';
				    FOR l_piece IN 0 .. CEIL(DBMS_LOB.GETLENGTH(p_value) / 8000) - 1 LOOP
				      l_hex := l_hex || RAWTOHEX(DBMS_LOB.SUBSTR(p_value, 8000, l_piece * 8000 + 1));
				    END LOOP;
				    RETURN l_hex || '"';
				  END l_penitent_blob;
				""");

		private final String code;
		private final List<Function> calls;

		Function(String code, Function... calls) {
			this.code = code;
			this.calls = List.of(calls);
		}

		/**
		 * The function that writes a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}: by {@code JSON_ARRAY}, through
		 * dynamic SQL, since 12.2's does not take the type ({@code ORA-40654}), and Oracle 11.2 has none, whose parser
		 * stops at its {@code NULL ON NULL} ({@code ORA-00907}, #707); and where it does not, by the fewest of
		 * {@code digits} digits that read back as the same value.
		 */
		private static String binary(String name, String type, int digits) {
			return String.format(java.util.Locale.ROOT, """
					  FUNCTION l_penitent_%1$s(p_value %2$s) RETURN VARCHAR2 IS
					    l_array     VARCHAR2(100);
					    l_text      VARCHAR2(100);
					    l_digits    VARCHAR2(100);
					    l_exponent  PLS_INTEGER;
					    l_not_taken EXCEPTION;
					    l_no_json   EXCEPTION;
					    PRAGMA EXCEPTION_INIT(l_not_taken, -40654);
					    PRAGMA EXCEPTION_INIT(l_no_json, -907);
					  BEGIN
					    IF p_value IS NULL THEN
					      RETURN 'null';
					    END IF;
					    BEGIN
					      EXECUTE IMMEDIATE 'SELECT JSON_ARRAY(:v NULL ON NULL) FROM DUAL' INTO l_array USING p_value;
					      RETURN SUBSTR(l_array, 2, LENGTH(l_array) - 2);
					    EXCEPTION
					      WHEN l_not_taken OR l_no_json THEN
					        NULL;
					    END;
					    IF p_value IS NAN THEN
					      RETURN '"Nan"';
					    ELSIF p_value IS INFINITE THEN
					      RETURN CASE WHEN p_value > 0 THEN '"Inf"' ELSE '"-Inf"' END;
					    ELSIF p_value = 0 THEN
					      RETURN '0';
					    END IF;
					    FOR l_precision IN 1 .. %3$d LOOP
					      l_text := TO_CHAR(ABS(p_value), 'FM9' || CASE WHEN l_precision > 1 THEN '.'
					        || RPAD('9', l_precision - 1, '9') END || 'EEEE', 'NLS_NUMERIC_CHARACTERS=''.,''');
					      l_digits := REPLACE(SUBSTR(l_text, 1, INSTR(l_text, 'E') - 1), '.');
					      l_exponent := TO_NUMBER(SUBSTR(l_text, INSTR(l_text, 'E') + 1));
					      EXIT WHEN TO_%2$s(l_digits || 'E' || (l_exponent - LENGTH(l_digits) + 1)) = ABS(p_value);
					    END LOOP;
					    RETURN l_penitent_decimal(p_value < 0, NVL(RTRIM(l_digits, '0'), '0'), l_exponent);
					  END l_penitent_%1$s;
					""", name, type, digits);
		}
	}

	/**
	 * Writes values as JSON in PL/SQL, and gives the declarations of the functions it used, for the declare section
	 * the written code runs in.
	 */
	static final class Writer {

		private final Set<Function> used = EnumSet.noneOf(Function.class);

		/**
		 * The PL/SQL expression, a {@code VARCHAR2} or a {@code CLOB}, that writes {@code value}, of the scalar type
		 * {@code dataType} as {@code ALL_ARGUMENTS} names it, as {@code JSON_ARRAY} does, {@code null} for SQL
		 * {@code NULL}; or {@code null} for a type it does not write.
		 */
		String scalar(String dataType, String value) {
			Function function = functionOf(dataType);
			return function == null ? null : call(function, value);
		}

		/** Text as a JSON string, escaped, or {@code null} for SQL {@code NULL}. */
		String quoted(String value) {
			return call(Function.QUOTED, value);
		}

		/** A number as JSON, or {@code null} for SQL {@code NULL}. */
		String number(String value) {
			return call(Function.NUMBER, value);
		}

		/** Bytes, of a {@code RAW} or a {@code BLOB}, as a JSON string of their hexadecimal digits. */
		String bytes(String dataType, String value) {
			return call(dataType.equals("BLOB") ? Function.BLOB : Function.RAW, value);
		}

		/** The declarations of the functions used so far, those they call first. */
		String declarations() {
			Set<Function> all = EnumSet.noneOf(Function.class);
			all.addAll(used);
			used.forEach(function -> all.addAll(function.calls));
			StringBuilder code = new StringBuilder();
			// in the order of the enum, where a function comes after those it calls
			for (Function function : Function.values()) {
				if (all.contains(function)) {
					code.append(function.code);
				}
			}
			return code.toString();
		}

		private String call(Function function, String value) {
			used.add(function);
			return "l_penitent_" + function.name().toLowerCase(java.util.Locale.ROOT) + "(" + value + ")";
		}
	}

	private JsonText() {
	}

	/**
	 * Text known to need no escaping, as hexadecimal digits or {@code true}, as a JSON string, or {@code null} for SQL
	 * {@code NULL}.
	 */
	static String plain(String value) {
		return "CASE WHEN " + value + " IS NULL THEN TO_CLOB('null') ELSE '\"' || " + value + " || '\"' END";
	}

	/** The function that writes a scalar of {@code dataType}, or {@code null} for one not written. */
	private static Function functionOf(String dataType) {
		if (dataType.startsWith("TIMESTAMP")) {
			return dataType.contains("TIME ZONE") ? Function.TIME_ZONE : Function.TIMESTAMP;
		}
		if (dataType.startsWith("INTERVAL DAY")) {
			return Function.DAY_TO_SECOND;
		}
		if (dataType.startsWith("INTERVAL YEAR")) {
			return Function.YEAR_TO_MONTH;
		}
		if (dataType.contains("PLS_INTEGER") || dataType.contains("BINARY_INTEGER")) {
			return Function.NUMBER;
		}
		return switch (dataType) {
			case "VARCHAR2", "VARCHAR", "CHAR", "LONG", "CLOB" -> Function.QUOTED;
			case "NUMBER", "FLOAT", "INTEGER" -> Function.NUMBER;
			case "BINARY_DOUBLE" -> Function.DOUBLE;
			case "BINARY_FLOAT" -> Function.FLOAT;
			case "DATE" -> Function.DATE;
			case "RAW", "LONG RAW" -> Function.RAW;
			case "BLOB" -> Function.BLOB;
			default -> null;
		};
	}

	/**
	 * A key of a JSON object, as JSON writes it, a Java string: an attribute's, a field's or a column's name, which
	 * holds no control character, escaped as {@link Function#QUOTED} escapes text.
	 */
	static String key(String name) {
		return "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}
}
