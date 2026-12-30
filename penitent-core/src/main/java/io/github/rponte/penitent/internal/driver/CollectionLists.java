package io.github.rponte.penitent.internal.driver;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.OracleDatetimeCodec;
import io.github.rponte.penitent.internal.convert.OracleIntervalCodec;
import io.github.rponte.penitent.internal.convert.OracleTimeZoneCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.SqlTypes;

/**
 * A {@code TABLE OF} or a {@code VARRAY} a package declares where the driver binds no such type, Oracle 11.2 (#452):
 * the routine takes a local variable of its type, which the block fills from lists the driver binds on every version,
 * Oracle's {@code SYS.ODCINUMBERLIST}, {@code SYS.ODCIVARCHAR2LIST}, {@code SYS.ODCIDATELIST} and
 * {@code SYS.ODCIRAWLIST}, documented in the Data Cartridge Developer's Guide, each a {@code VARRAY(32767)}; and
 * reads back the same way. An {@code IN OUT} is the input, then the output.
 *
 * <pre>{@code
 * DECLARE penitent_1 OWNER.PKG.NUMS; penitent_1c PLS_INTEGER; penitent_1i PLS_INTEGER; penitent_1k PLS_INTEGER;
 *         penitent_1_0 SYS.ODCINUMBERLIST;
 * BEGIN penitent_1c := ?; penitent_1_0 := ?;
 * IF penitent_1c >= 0 THEN penitent_1 := OWNER.PKG.NUMS(); penitent_1.EXTEND(penitent_1c);
 *   FOR penitent_1x IN 1 .. penitent_1c LOOP penitent_1(penitent_1x) := penitent_1_0(penitent_1x); END LOOP; END IF;
 * ? := OWNER.PKG.F(P => penitent_1); END;
 * }</pre>
 *
 * A {@code NULL} collection is a count of {@code -1}. An element of a RECORD goes by its fields, a list for each, its
 * nested RECORDs' fields too. Each element crosses whole, by its family:
 * <ul>
 * <li>a number as itself, a {@code BOOLEAN} as {@code 1}, {@code 0} or {@code NULL}; a text and a {@code ROWID} as a
 * {@code VARCHAR2} of up to 4,000 bytes; a {@code RAW} of up to 2,000 bytes; a {@code DATE} as itself;</li>
 * <li>a national text as its UTF-8, a {@code RAW} of up to 2,000 bytes; a {@code BINARY_DOUBLE} or a
 * {@code BINARY_FLOAT} as its IEEE 754 bytes, {@code UTL_RAW.CAST_FROM_BINARY_DOUBLE};</li>
 * <li>a {@code TIMESTAMP} as its date and its nanoseconds; with a local time zone, its local time in the database's
 * zone, as Oracle stores it; with a time zone, its time in UTC, as Oracle stores it, and its region or offset, as
 * {@code TZR} shows it;</li>
 * <li>an {@code INTERVAL} as its text, every digit of it.</li>
 * </ul>
 * One that does not fit its list is refused, naming it, before the routine runs or, read, after it: more than 32,767
 * elements, a text above 4,000 bytes, a {@code RAW} or a national text above 2,000. A {@code LOB}, an OBJECT and a
 * collection as an element, which no list holds, are refused before the call.
 */
public final class CollectionLists implements BlockCarrier {

	/** The most elements a list holds, its {@code VARRAY}'s limit. */
	public static final int MOST_ELEMENTS = 32767;

	/** The lists, by the type of their elements. */
	enum Lane {
		NUMBERS("SYS.ODCINUMBERLIST"), TEXTS("SYS.ODCIVARCHAR2LIST"), DATES("SYS.ODCIDATELIST"), RAWS("SYS.ODCIRAWLIST");

		final String type;

		Lane(String type) {
			this.type = type;
		}
	}

	/** How an element, or a RECORD's field, crosses, by its family. */
	public enum Kind {
		NUMBER(Lane.NUMBERS), FLAG(Lane.NUMBERS), TEXT(Lane.TEXTS), RAW(Lane.RAWS), NATIONAL(Lane.RAWS),
		DOUBLE(Lane.RAWS), FLOAT(Lane.RAWS), DATE(Lane.DATES), TIMESTAMP(Lane.DATES, Lane.NUMBERS),
		LOCAL(Lane.DATES, Lane.NUMBERS), ZONED(Lane.DATES, Lane.NUMBERS, Lane.TEXTS), DAY_TO_SECOND(Lane.TEXTS),
		YEAR_TO_MONTH(Lane.TEXTS);

		final Lane[] lanes;

		Kind(Lane... lanes) {
			this.lanes = lanes;
		}

		/**
		 * The kind of an element or a field bound with {@code sqlType}, a {@code BOOLEAN} if {@code flag}; {@code null}
		 * for one no list holds: a {@code LOB}, an OBJECT, a collection.
		 */
		public static Kind of(int sqlType, boolean flag) {
			if (flag) {
				return FLAG;
			}
			return switch (sqlType) {
				case Types.NUMERIC -> NUMBER;
				case Types.VARCHAR -> TEXT;
				case Types.NVARCHAR -> NATIONAL;
				case Types.BINARY -> RAW;
				case SqlTypes.BINARY_DOUBLE -> DOUBLE;
				case SqlTypes.BINARY_FLOAT -> FLOAT;
				case Types.DATE -> DATE;
				case Types.TIMESTAMP -> TIMESTAMP;
				case SqlTypes.TIMESTAMPLTZ -> LOCAL;
				case SqlTypes.TIMESTAMPTZ -> ZONED;
				case SqlTypes.INTERVALDS -> DAY_TO_SECOND;
				case SqlTypes.INTERVALYM -> YEAR_TO_MONTH;
				default -> null;
			};
		}
	}

	/**
	 * A scalar the element holds, the element itself or a RECORD's field: {@code path} from the element, as
	 * {@code ."INNER"."CODE"}, empty for the element; {@code at} its indexes in the nested attributes; {@code first}
	 * its first list's number.
	 */
	private record Leaf(String path, int[] at, Kind kind, int first) {
	}

	/** An element of a RECORD's shape: the fields, each with its own fields if it is a RECORD. */
	public record Shape(String typeName, List<RecordFields.Field> fields) {
	}

	private final String type;
	private final Shape shape;
	private final String what;
	private final List<Leaf> leaves;
	private final List<Lane> lanes;

	/**
	 * A collection of scalars of {@code kind}.
	 *
	 * @param type the collection, as PL/SQL declares a variable of it, and calls its constructor
	 * @param what the argument, as a refusal names it: {@code P_VALUE of OWNER.PKG.F}
	 */
	public CollectionLists(String type, Kind kind, String what) {
		this(type, null, List.of(new Leaf("", new int[0], kind, 0)), what);
	}

	/** A collection of RECORDs of {@code shape}, each field of a kind a list holds. */
	public CollectionLists(String type, Shape shape, String what) {
		this(type, shape, leavesOf(shape.fields()), what);
	}

	private CollectionLists(String type, Shape shape, List<Leaf> leaves, String what) {
		this.type = type;
		this.shape = shape;
		this.what = what;
		List<Leaf> numbered = new ArrayList<>();
		List<Lane> lanes = new ArrayList<>();
		for (Leaf leaf : leaves) {
			numbered.add(new Leaf(leaf.path(), leaf.at(), leaf.kind(), lanes.size()));
			lanes.addAll(List.of(leaf.kind().lanes));
		}
		this.leaves = List.copyOf(numbered);
		this.lanes = List.copyOf(lanes);
	}

	private static List<Leaf> leavesOf(List<RecordFields.Field> fields) {
		List<Leaf> leaves = new ArrayList<>();
		collect(fields, "", new int[0], leaves);
		return leaves;
	}

	private static void collect(List<RecordFields.Field> fields, String path, int[] at, List<Leaf> leaves) {
		for (int i = 0; i < fields.size(); i++) {
			RecordFields.Field field = fields.get(i);
			int[] here = java.util.Arrays.copyOf(at, at.length + 1);
			here[at.length] = i;
			if (field.isRecord()) {
				collect(field.fields(), path + "." + field.name(), here, leaves);
			} else {
				Kind kind = Kind.of(field.sqlType(), field.flag());
				if (kind == null) {
					throw new IllegalArgumentException("a field no list holds: " + field);
				}
				leaves.add(new Leaf(path + "." + field.name(), here, kind, 0));
			}
		}
	}

	@Override
	public String variableType() {
		return type;
	}

	@Override
	public List<String> declarations(String variable) {
		List<String> declared = new ArrayList<>(List.of(variable + " " + type + ";", variable + "c PLS_INTEGER;",
				variable + "i PLS_INTEGER;", variable + "k PLS_INTEGER;"));
		for (int j = 0; j < lanes.size(); j++) {
			declared.add(variable + "_" + j + " " + lanes.get(j).type + ";");
		}
		return declared;
	}

	@Override
	public int binds() {
		return 1 + lanes.size();
	}

	@Override
	public String input(String variable) {
		StringBuilder sql = new StringBuilder(variable + "c := ?;");
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(' ').append(variable).append('_').append(j).append(" := ?;");
		}
		String x = variable + "x";
		sql.append(" IF ").append(variable).append("c >= 0 THEN ").append(variable).append(" := ").append(type)
				.append("(); ").append(variable).append(".EXTEND(").append(variable).append("c); FOR ").append(x)
				.append(" IN 1 .. ").append(variable).append("c LOOP");
		for (Leaf leaf : leaves) {
			sql.append(' ').append(variable).append('(').append(x).append(')').append(leaf.path()).append(" := ")
					.append(in(leaf, variable, x)).append(';');
		}
		return sql.append(" END LOOP; END IF;").toString();
	}

	/** The element's or field's value, at {@code x}, from its lists. */
	private static String in(Leaf leaf, String variable, String x) {
		String[] lists = new String[leaf.kind().lanes.length];
		for (int l = 0; l < lists.length; l++) {
			lists[l] = variable + "_" + (leaf.first() + l) + "(" + x + ")";
		}
		// from its own fields: Oracle 11.2 compiles no CAST of a DATE AS TIMESTAMP(9) in PL/SQL, PLS-00906
		String at = "TO_TIMESTAMP(TO_CHAR(" + lists[0] + ", 'SYYYY-MM-DD HH24:MI:SS'), 'SYYYY-MM-DD HH24:MI:SS')";
		return switch (leaf.kind()) {
			case NUMBER, TEXT, RAW, DATE -> lists[0];
			case FLAG -> "(" + lists[0] + " = 1)";
			case NATIONAL -> "UTL_I18N.RAW_TO_NCHAR(" + lists[0] + ", 'AL32UTF8')";
			case DOUBLE -> "UTL_RAW.CAST_TO_BINARY_DOUBLE(" + lists[0] + ")";
			case FLOAT -> "UTL_RAW.CAST_TO_BINARY_FLOAT(" + lists[0] + ")";
			case TIMESTAMP -> at + " + NUMTODSINTERVAL(" + lists[1] + " / 1000000000, 'SECOND')";
			case LOCAL -> "FROM_TZ(" + at + " + NUMTODSINTERVAL(" + lists[1] + " / 1000000000, 'SECOND'), DBTIMEZONE)";
			case ZONED -> "FROM_TZ(" + at + " + NUMTODSINTERVAL(" + lists[1] + " / 1000000000, 'SECOND'), '+00:00')"
					+ " AT TIME ZONE " + lists[2];
			case DAY_TO_SECOND -> "TO_DSINTERVAL(" + lists[0] + ")";
			case YEAR_TO_MONTH -> "TO_YMINTERVAL(" + lists[0] + ")";
		};
	}

	@Override
	public String output(String variable) {
		StringBuilder sql = new StringBuilder();
		String count = variable + "c";
		String i = variable + "i";
		String k = variable + "k";
		sql.append(count).append(" := CASE WHEN ").append(variable).append(" IS NULL THEN -1 ELSE ").append(variable)
				.append(".COUNT END;");
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(' ').append(variable).append('_').append(j).append(" := ").append(lanes.get(j).type)
					.append("();");
		}
		sql.append(" IF ").append(count).append(" > ").append(MOST_ELEMENTS).append(" THEN ")
				.append(refusal(literal(what + " has ") + " || " + count + " || "
						+ literal(" elements, and Oracle 11.2's driver reads a collection a package declares only"
								+ " through a list of at most " + MOST_ELEMENTS + " (#452)")))
				.append(" END IF;");
		sql.append(" IF ").append(count).append(" > 0 THEN");
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(' ').append(variable).append('_').append(j).append(".EXTEND(").append(count).append(");");
		}
		sql.append(' ').append(k).append(" := 0; ").append(i).append(" := ").append(variable).append(".FIRST; WHILE ")
				.append(i).append(" IS NOT NULL LOOP ").append(k).append(" := ").append(k).append(" + 1; BEGIN");
		for (Leaf leaf : leaves) {
			String value = variable + "(" + i + ")" + leaf.path();
			String[] outs = out(leaf.kind(), value);
			for (int l = 0; l < outs.length; l++) {
				sql.append(' ').append(variable).append('_').append(leaf.first() + l).append('(').append(k)
						.append(") := ").append(outs[l]).append(';');
			}
		}
		sql.append(" EXCEPTION WHEN VALUE_ERROR THEN ")
				.append(refusal(literal(what + ": its element ") + " || " + k + " || "
						+ literal(" does not fit the list Oracle 11.2's driver reads it through (#452): a text above"
								+ " 4,000 bytes, or a RAW or a national text above 2,000: ") + " || SQLERRM"))
				.append(" END; ").append(i).append(" := ").append(variable).append(".NEXT(").append(i)
				.append("); END LOOP; END IF; ? := ").append(count).append(';');
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(" ? := ").append(variable).append('_').append(j).append(';');
		}
		return sql.toString();
	}

	/** The values the element's or field's lists take, from {@code value}. */
	private static String[] out(Kind kind, String value) {
		return switch (kind) {
			case NUMBER, TEXT, RAW, DATE -> new String[] { value };
			case FLAG -> new String[] { "CASE WHEN " + value + " THEN 1 WHEN NOT " + value + " THEN 0 END" };
			case NATIONAL -> new String[] { "UTL_I18N.STRING_TO_RAW(" + value + ", 'AL32UTF8')" };
			case DOUBLE -> new String[] { "UTL_RAW.CAST_FROM_BINARY_DOUBLE(" + value + ")" };
			case FLOAT -> new String[] { "UTL_RAW.CAST_FROM_BINARY_FLOAT(" + value + ")" };
			case TIMESTAMP -> split(value);
			case LOCAL -> split("(CAST(" + value + " AS TIMESTAMP WITH TIME ZONE) AT TIME ZONE DBTIMEZONE)");
			case ZONED -> {
				String[] utc = split("SYS_EXTRACT_UTC(" + value + ")");
				yield new String[] { utc[0], utc[1], "TO_CHAR(" + value + ", 'TZR')" };
			}
			case DAY_TO_SECOND, YEAR_TO_MONTH -> new String[] { "TO_CHAR(" + value + ")" };
		};
	}

	/** A timestamp's date, to the second, and its nanoseconds, with no conversion but its own fields. */
	private static String[] split(String timestamp) {
		return new String[] {
				"TO_DATE(TO_CHAR(" + timestamp + ", 'SYYYY-MM-DD HH24:MI:SS'), 'SYYYY-MM-DD HH24:MI:SS')",
				"TO_NUMBER(TO_CHAR(" + timestamp + ", 'FF9'))" };
	}

	private static String refusal(String message) {
		return "RAISE_APPLICATION_ERROR(-" + IndexByText.REFUSED + ", " + literal(IndexByText.MARK) + " || " + message
				+ ");";
	}

	private static String literal(String text) {
		return "'" + text.replace("'", "''") + "'";
	}

	/** Binds {@code value}, a {@code LocalArray}'s elements, as its count and its lists, from {@code position}. */
	@Override
	public void bind(CallableStatement statement, int position, Object value) throws SQLException {
		Object[] elements = (Object[]) ((Array) value).getArray();
		if (elements.length > MOST_ELEMENTS) {
			throw new PlsqlMappingException(what + " has " + elements.length + " elements, and Oracle 11.2's driver"
					+ " sends a collection a package declares only through a list of at most " + MOST_ELEMENTS
					+ " (#452)");
		}
		Connection connection = statement.getConnection();
		Object[][] held = new Object[lanes.size()][elements.length];
		for (int e = 0; e < elements.length; e++) {
			for (Leaf leaf : leaves) {
				Object[] crossed = toLists(leaf.kind(), valueAt(elements[e], leaf.at()), connection, e + 1);
				for (int l = 0; l < crossed.length; l++) {
					held[leaf.first() + l][e] = crossed[l];
				}
			}
		}
		statement.setInt(position, elements.length);
		for (int j = 0; j < lanes.size(); j++) {
			statement.setArray(position + 1 + j, list(connection, lanes.get(j), held[j]));
		}
	}

	private Array list(Connection connection, Lane lane, Object[] values) throws SQLException {
		try {
			return connection.unwrap(oracle.jdbc.OracleConnection.class).createOracleArray(lane.type, values);
		} catch (SQLException e) {
			if (e.getErrorCode() == 17072) {
				throw new PlsqlMappingException(what + ": an element does not fit the list Oracle 11.2's driver sends"
						+ " it through (#452), a text above 4,000 bytes: " + e.getMessage(), e);
			}
			throw e;
		}
	}

	private static Object valueAt(Object element, int[] at) throws SQLException {
		Object held = element;
		for (int index : at) {
			if (held == null) {
				return null;
			}
			held = ((Struct) held).getAttributes()[index];
		}
		return held;
	}

	/** {@code value}, an element or a field as its writer gave it, as its lists take it. */
	private Object[] toLists(Kind kind, Object value, Connection connection, int index) throws SQLException {
		if (value == null) {
			return new Object[kind.lanes.length];
		}
		return switch (kind) {
			case NUMBER -> new Object[] { value };
			case TEXT -> new Object[] { fittingText(value, connection, index) };
			case FLAG -> new Object[] { value instanceof Boolean b ? (b ? BigDecimal.ONE : BigDecimal.ZERO) : value };
			case RAW -> new Object[] { fitting((byte[]) value, index, "a RAW") };
			case NATIONAL -> new Object[] { fitting(value.toString().getBytes(StandardCharsets.UTF_8), index,
					"a national text, in UTF-8,") };
			case DOUBLE -> new Object[] { ByteBuffer.allocate(8).putDouble(number(value, index).doubleValue()).array() };
			case FLOAT -> new Object[] { ByteBuffer.allocate(4).putFloat(number(value, index).floatValue()).array() };
			case DATE -> new Object[] { new oracle.sql.DATE(java.util.Arrays.copyOf(localBytes(value, "DATE", index), 7)) };
			case TIMESTAMP -> dateAndNanos(localBytes(value, "TIMESTAMP", index));
			case LOCAL -> dateAndNanos(localTimeZoneBytes(value, connection, index));
			case ZONED -> zoned(value, index);
			case DAY_TO_SECOND -> new Object[] { dayToSecond(value, index) };
			case YEAR_TO_MONTH -> new Object[] { yearToMonth(value, index) };
		};
	}

	/** A text of at most 4,000 bytes in the database's character set, an {@code ODCIVARCHAR2LIST}'s element. */
	private Object fittingText(Object value, Connection connection, int index) {
		if (value instanceof String text && text.length() > 1000) {
			long bytes = io.github.rponte.penitent.internal.convert.DatabaseCharset.bytesIn(text,
					io.github.rponte.penitent.internal.convert.DatabaseCharset.of(connection));
			if (bytes > 4000) {
				throw new PlsqlMappingException(what + ": its element " + index + " is a text of " + bytes
						+ " bytes, and Oracle 11.2's driver sends a collection a package declares only through a list"
						+ " of VARCHAR2(4000), at most 4,000 bytes (#452)");
			}
		}
		return value;
	}

	private byte[] fitting(byte[] bytes, int index, String what) {
		if (bytes.length > 2000) {
			throw new PlsqlMappingException(this.what + ": its element " + index + " is " + what + " of "
					+ bytes.length + " bytes, and Oracle 11.2's driver sends a collection a package declares only"
					+ " through a list of RAW(2000) (#452)");
		}
		return bytes;
	}

	/** A date and time without a zone, as Oracle's bytes: a {@code DATE}'s 7, a {@code TIMESTAMP}'s 11. */
	private byte[] localBytes(Object value, String oracleType, int index) throws SQLException {
		// a DATE's fraction dropped as Oracle drops it, a date alone a TIMESTAMP at midnight
		Object driver = ScalarCodec.forDriver(value, oracleType);
		if (driver instanceof oracle.sql.TIMESTAMP timestamp) {
			return timestamp.toBytes();
		}
		if (driver instanceof oracle.sql.DATE date) {
			return date.toBytes();
		}
		if (driver instanceof Timestamp timestamp) {
			// the local time it stands for, as the driver sends it
			return OracleDatetimeCodec.encodeTimestamp(timestamp.toLocalDateTime()).toBytes();
		}
		if (driver instanceof java.sql.Date date) {
			return OracleDatetimeCodec.encodeDate(date.toLocalDate()).toBytes();
		}
		throw unexpected(value, index);
	}

	private byte[] localTimeZoneBytes(Object value, Connection connection, int index) throws SQLException {
		if (value instanceof oracle.sql.TIMESTAMPLTZ local) {
			return local.toBytes();
		}
		if (value instanceof OffsetDateTime || value instanceof ZonedDateTime) {
			return ((oracle.sql.TIMESTAMPLTZ) OracleTimeZoneCodec.forComposite("TIMESTAMP WITH LOCAL TIME ZONE", value,
					connection)).toBytes();
		}
		throw unexpected(value, index);
	}

	/** A binary floating point's value, as its writer gave it: a Java number, or the driver's own type. */
	private Number number(Object value, int index) throws SQLException {
		if (value instanceof Number number) {
			return number;
		}
		if (value instanceof oracle.sql.BINARY_DOUBLE d) {
			return d.doubleValue();
		}
		if (value instanceof oracle.sql.BINARY_FLOAT f) {
			return f.floatValue();
		}
		throw unexpected(value, index);
	}

	/** Oracle's bytes split as the lists carry them: the date, then the nanoseconds of a timestamp's 11. */
	private static Object[] dateAndNanos(byte[] bytes) {
		long nanos = bytes.length < 11 ? 0 : ByteBuffer.wrap(bytes, 7, 4).getInt() & 0xFFFFFFFFL;
		return new Object[] { new oracle.sql.DATE(java.util.Arrays.copyOf(bytes, 7)), BigDecimal.valueOf(nanos) };
	}

	private Object[] zoned(Object value, int index) throws SQLException {
		ZonedDateTime zoned;
		if (value instanceof ZonedDateTime z) {
			zoned = z;
		} else if (value instanceof OffsetDateTime o) {
			zoned = o.toZonedDateTime();
		} else if (value instanceof oracle.sql.TIMESTAMPTZ t) {
			zoned = OracleTimeZoneCodec.decodeTimestampTz(t.toBytes());
		} else if (value instanceof Timestamp t) {
			// the local time it stands for, in the JVM's zone, as the driver sends it
			zoned = t.toLocalDateTime().atZone(ZoneId.systemDefault());
		} else {
			throw unexpected(value, index);
		}
		LocalDateTime utc = zoned.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
		Object[] dateAndNanos = dateAndNanos(OracleDatetimeCodec.encodeTimestamp(utc).toBytes());
		ZoneId zone = zoned.getZone();
		String region = zone instanceof ZoneOffset offset
				? (offset.getTotalSeconds() == 0 ? "+00:00" : offset.getId())
				: zone.getId();
		return new Object[] { dateAndNanos[0], dateAndNanos[1], region };
	}

	private String dayToSecond(Object value, int index) throws SQLException {
		Duration duration = value instanceof oracle.sql.INTERVALDS interval
				? OracleIntervalCodec.duration(interval.toBytes())
				: value instanceof Duration d ? d : null;
		if (duration == null) {
			throw unexpected(value, index);
		}
		Duration magnitude = duration.abs();
		return (duration.isNegative() ? "-" : "+") + magnitude.toDays() + " " + magnitude.toHoursPart() + ":"
				+ magnitude.toMinutesPart() + ":" + magnitude.toSecondsPart() + "."
				+ String.format(java.util.Locale.ROOT, "%09d", magnitude.toNanosPart());
	}

	private String yearToMonth(Object value, int index) throws SQLException {
		Period period = value instanceof oracle.sql.INTERVALYM interval
				? OracleIntervalCodec.period(interval.toBytes())
				: value instanceof Period p ? p : null;
		if (period == null) {
			throw unexpected(value, index);
		}
		long months = period.toTotalMonths();
		long magnitude = Math.abs(months);
		return (months < 0 ? "-" : "+") + magnitude / 12 + "-" + magnitude % 12;
	}

	private PlsqlMappingException unexpected(Object value, int index) {
		return new PlsqlMappingException(what + ": its element " + index + " is a " + value.getClass().getName()
				+ ", which Penitent does not send through Oracle 11.2's lists (#452)");
	}

	/** A {@code NULL} collection, a count of {@code -1}, and empty lists. */
	@Override
	public void bindNull(CallableStatement statement, int position) throws SQLException {
		Connection connection = statement.getConnection();
		statement.setInt(position, -1);
		for (int j = 0; j < lanes.size(); j++) {
			statement.setArray(position + 1 + j, list(connection, lanes.get(j), new Object[0]));
		}
	}

	@Override
	public void registerOut(CallableStatement statement, int position) throws SQLException {
		statement.registerOutParameter(position, Types.INTEGER);
		for (int j = 0; j < lanes.size(); j++) {
			statement.registerOutParameter(position + 1 + j, Types.ARRAY, lanes.get(j).type);
		}
	}

	/**
	 * The collection handed back from {@code position}: its elements as the driver gives a collection's, a RECORD's as
	 * a {@code LocalStruct}; {@code null} for a {@code NULL} one.
	 */
	public Object[] read(CallableStatement statement, int position) throws SQLException {
		int count = statement.getInt(position);
		if (count < 0) {
			return null;
		}
		Object[][] held = new Object[lanes.size()][];
		for (int j = 0; j < lanes.size(); j++) {
			Array array = (Array) statement.getObject(position + 1 + j);
			Object real = DriverBoundary.real(array);
			held[j] = lanes.get(j) == Lane.DATES && real instanceof oracle.sql.ARRAY oracle
					? DriverBoundary.guarded("ARRAY.getOracleArray", null, oracle::getOracleArray)
					: (Object[]) array.getArray();
		}
		Object[] elements = new Object[count];
		for (int e = 0; e < count; e++) {
			Object[] values = new Object[leaves.size()];
			for (int f = 0; f < leaves.size(); f++) {
				Leaf leaf = leaves.get(f);
				Object[] crossed = new Object[leaf.kind().lanes.length];
				for (int l = 0; l < crossed.length; l++) {
					crossed[l] = held[leaf.first() + l][e];
				}
				values[f] = fromLists(leaf.kind(), crossed);
			}
			elements[e] = shape == null ? values[0] : build(shape.typeName(), shape.fields(), values, new int[] { 0 });
		}
		return elements;
	}

	private static Struct build(String typeName, List<RecordFields.Field> fields, Object[] values, int[] next) {
		Object[] attributes = new Object[fields.size()];
		for (int i = 0; i < fields.size(); i++) {
			RecordFields.Field field = fields.get(i);
			attributes[i] = field.isRecord() ? build(field.type(), field.fields(), values, next) : values[next[0]++];
		}
		return new io.github.rponte.penitent.internal.binding.LocalStruct(typeName, attributes);
	}

	private static final Pattern DAY_TO_SECOND = Pattern.compile("([+-])(\\d+) (\\d+):(\\d+):(\\d+)(?:\\.(\\d+))?");
	private static final Pattern YEAR_TO_MONTH = Pattern.compile("([+-])(\\d+)-(\\d+)");

	/** An element or a field from its lists, as the driver gives it in a collection. */
	private static Object fromLists(Kind kind, Object[] crossed) {
		if (crossed[0] == null) {
			return null;
		}
		return switch (kind) {
			case NUMBER, FLAG, TEXT, RAW, DATE -> crossed[0];
			case NATIONAL -> new String((byte[]) crossed[0], StandardCharsets.UTF_8);
			case DOUBLE -> ByteBuffer.wrap((byte[]) crossed[0]).getDouble();
			case FLOAT -> ByteBuffer.wrap((byte[]) crossed[0]).getFloat();
			case TIMESTAMP -> new oracle.sql.TIMESTAMP(timestampBytes(crossed));
			case LOCAL -> new oracle.sql.TIMESTAMPLTZ(timestampBytes(crossed));
			case ZONED -> {
				LocalDateTime utc = OracleDatetimeCodec.decode(timestampBytes(crossed));
				String region = (String) crossed[2];
				ZoneId zone = region.startsWith("+") || region.startsWith("-") ? ZoneOffset.of(region)
						: regionOf(region);
				yield utc.atZone(ZoneOffset.UTC).withZoneSameInstant(zone);
			}
			case DAY_TO_SECOND -> OracleIntervalCodec.encode(dayToSecond((String) crossed[0]));
			case YEAR_TO_MONTH -> OracleIntervalCodec.encode(yearToMonth((String) crossed[0]));
		};
	}

	/** Java's regions by their names in capitals, as {@code TZR} shows Oracle's: {@code AMERICA/SAO_PAULO}. */
	private static final java.util.Map<String, String> REGIONS = ZoneId.getAvailableZoneIds().stream()
			.collect(java.util.stream.Collectors.toMap(id -> id.toUpperCase(java.util.Locale.ROOT), id -> id,
					(a, b) -> a));

	private static ZoneId regionOf(String region) {
		String id = REGIONS.get(region.toUpperCase(java.util.Locale.ROOT));
		if (id == null) {
			throw new ScalarCodec.ConversionException("the time zone region " + region + " is unknown to this JVM");
		}
		return ZoneId.of(id);
	}

	/** A timestamp's 11 bytes, from its date's 7 and its nanoseconds. */
	private static byte[] timestampBytes(Object[] crossed) {
		byte[] date = ((oracle.sql.DATE) crossed[0]).toBytes();
		int nanos = crossed[1] == null ? 0 : ((BigDecimal) crossed[1]).intValueExact();
		return ByteBuffer.allocate(11).put(date, 0, 7).putInt(nanos).array();
	}

	private static Duration dayToSecond(String text) {
		Matcher m = DAY_TO_SECOND.matcher(text.strip());
		if (!m.matches()) {
			throw new IllegalStateException("an INTERVAL DAY TO SECOND Oracle showed as " + text);
		}
		String fraction = m.group(6) == null ? "0" : (m.group(6) + "000000000").substring(0, 9);
		Duration magnitude = Duration.ofDays(Long.parseLong(m.group(2))).plusHours(Long.parseLong(m.group(3)))
				.plusMinutes(Long.parseLong(m.group(4))).plusSeconds(Long.parseLong(m.group(5)))
				.plusNanos(Long.parseLong(fraction));
		return m.group(1).equals("-") ? magnitude.negated() : magnitude;
	}

	private static Period yearToMonth(String text) {
		Matcher m = YEAR_TO_MONTH.matcher(text.strip());
		if (!m.matches()) {
			throw new IllegalStateException("an INTERVAL YEAR TO MONTH Oracle showed as " + text);
		}
		Period magnitude = Period.of(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), 0);
		return m.group(1).equals("-") ? magnitude.negated() : magnitude;
	}
}
