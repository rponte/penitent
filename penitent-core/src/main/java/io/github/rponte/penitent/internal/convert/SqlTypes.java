package io.github.rponte.penitent.internal.convert;

/**
 * The JDBC type each Oracle type a parameter, a return value or a block's value is bound and registered with, by its
 * name as {@code ALL_ARGUMENTS} gives it, and the driver's own codes for Oracle's types, repeated so that the driver's
 * {@code OracleTypes} stays out (#588). Each {@code OracleType} keeps its own, computed once.
 */
public final class SqlTypes {

	public static final int BINARY_FLOAT = 100;
	public static final int BINARY_DOUBLE = 101;
	public static final int TIMESTAMPTZ = -101;
	public static final int TIMESTAMPLTZ = -102;
	public static final int INTERVALYM = -103;
	public static final int INTERVALDS = -104;
	/** {@code OracleTypes.JSON}: the JSON type of Oracle 21c and later, which drivers 21 and later know. */
	public static final int JSON = 2016;
	/** {@code OracleTypes.PLSQL_BOOLEAN}, for every {@code BOOLEAN} the library binds: see {@code Jdbc}. */
	public static final int PLSQL_BOOLEAN = 252;

	/** No JDBC type: a type Penitent does not carry, which {@code RoutineValidation} refuses before the call (#490). */
	public static final int NONE = Integer.MIN_VALUE;

	/** What PL/SQL holds of a {@code VARCHAR2} or a {@code RAW}, in bytes. */
	public static final int PLSQL_LIMIT = 32_767;

	/** The most characters a text can have without reaching {@link #PLSQL_LIMIT} bytes, in any character set. */
	public static final int ALWAYS_WITHIN = PLSQL_LIMIT / 3;

	private SqlTypes() {
	}

	/** {@code dataType}'s JDBC type, or {@link #NONE}: each a case of its own, with no type text by default (#488). */
	public static int of(String dataType) {
		return switch (dataType) {
			// RECORD and %ROWTYPE travel as STRUCT, with the qualified name
			case "OBJECT", "PL/SQL RECORD" -> java.sql.Types.STRUCT;
			case "TABLE", "VARRAY", "PL/SQL TABLE" -> java.sql.Types.ARRAY;
			case "REF CURSOR" -> java.sql.Types.REF_CURSOR;
			// BOOLEAN became a first-class SQL type in 23ai; before that it could only be
			// exposed through a wrapper, which is why older schemas often have _WRAP packages
			case "BOOLEAN", "PL/SQL BOOLEAN" -> PLSQL_BOOLEAN;
			// numerics always with their real type: as VARCHAR, the database would format the value
			// using the session's NLS settings, and "1,5" would no longer be a number on this side
			// PLS_INTEGER too: as VARCHAR, an IN OUT failed with ORA-17012, the output registered as text and the input
			// bound as a number, and a null ran another version of an overload, of VARCHAR2 or none at all (#488)
			case "NUMBER", "FLOAT", "BINARY_INTEGER", "PLS_INTEGER" -> java.sql.Types.NUMERIC;
			case "BINARY_DOUBLE" -> BINARY_DOUBLE;
			case "BINARY_FLOAT" -> BINARY_FLOAT;
			case "DATE" -> java.sql.Types.DATE;
			case "TIMESTAMP" -> java.sql.Types.TIMESTAMP;
			case "TIMESTAMP WITH TIME ZONE" -> TIMESTAMPTZ;
			case "TIMESTAMP WITH LOCAL TIME ZONE" -> TIMESTAMPLTZ;
			// as VARCHAR, a CLOB stops at 32 KB, a BLOB does not bind (PLS-00382), and a RAW comes back
			// as hexadecimal text
			// in the national character set, which PL/SQL holds it in: as VARCHAR, a text of 16,383 characters of three
			// bytes in the database's character set failed with ORA-06502, too small a buffer (#215)
			case "NVARCHAR2" -> java.sql.Types.NVARCHAR;
			case "NCHAR" -> java.sql.Types.NCHAR;
			case "CLOB" -> java.sql.Types.CLOB;
			case "NCLOB" -> java.sql.Types.NCLOB;
			case "BLOB" -> java.sql.Types.BLOB;
			case "RAW" -> java.sql.Types.BINARY; // Oraclejava.sql.Types.RAW: as VARBINARY, ORA-17012
			// as VARCHAR, the bytes come back as hexadecimal text, at twice their size (#124)
			case "LONG RAW" -> java.sql.Types.BINARY;
			case "INTERVAL DAY TO SECOND" -> INTERVALDS;
			// as VARCHAR, a JSON parameter yields PLS-00306 and a JSON return value PLS-00382: the database does not
			// convert text to JSON for a bind, so it goes with its own type, as the JSON text
			case "JSON" -> JSON;
			case "INTERVAL YEAR TO MONTH" -> INTERVALYM;
			// the texts, which a ROWID and a UROWID cross as; PL/SQL takes a ROWID's text unchecked, as it does in a block
			case "VARCHAR2", "VARCHAR", "CHAR", "LONG", "ROWID", "UROWID" -> java.sql.Types.VARCHAR;
			// no type is text by default: one bound as text that is not, as PLS_INTEGER was, ran another version of an
			// overload with no error (#488); RoutineValidation refuses a type Penitent does not carry before the call
			// (#490), so one left out here is a bug of Penitent's, and fails as one
			default -> NONE;
		};
	}

	/**
	 * {@code value} bound as a {@code BINARY_DOUBLE} or a {@code BINARY_FLOAT}, the Oracle types that hold {@code NaN}
	 * and the infinities, through the driver's own methods: drivers 21 and 23 also take {@code setObject} with the
	 * type's code, and driver 19 refuses it as an invalid column type.
	 */
	public static void setBinaryFloatingPoint(java.sql.PreparedStatement statement, int position, Number value,
			String dataType) throws java.sql.SQLException {
		oracle.jdbc.OraclePreparedStatement oracle = statement.unwrap(oracle.jdbc.OraclePreparedStatement.class);
		if ("BINARY_FLOAT".equals(dataType)) {
			oracle.setBinaryFloat(position, value.floatValue());
		} else {
			oracle.setBinaryDouble(position, value.doubleValue());
		}
	}
}
