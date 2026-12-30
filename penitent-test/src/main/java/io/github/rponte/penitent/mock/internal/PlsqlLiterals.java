package io.github.rponte.penitent.mock.internal;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

import io.github.rponte.penitent.internal.convert.OracleDatetimeLimits;
import io.github.rponte.penitent.internal.convert.OracleIntervalCodec;
import io.github.rponte.penitent.internal.convert.OracleTimeZoneCodec;

import oracle.jdbc.OracleArray;
import oracle.sql.INTERVALDS;
import oracle.sql.INTERVALYM;

/**
 * Java values written as PL/SQL, for the code the mocks generate: numbers, {@code NaN} and the infinities, text, a
 * {@code CLOB} above one literal in pieces, booleans, dates, timestamps, time zones, intervals and bytes up to
 * {@value #MAX_BYTES}; and, through {@link #constructor}, object types, collections, RECORDs, {@code %ROWTYPE} records
 * and {@code INDEX BY} collections, as the driver has them. Each form was measured on Oracle 19c, 21c and 23ai.
 * Any other value is refused with a message that says so, rather than written in a way that might compare wrongly.
 */
public final class PlsqlLiterals {

	/** The time of a {@code TIMESTAMP} literal; its day is written by {@link #day}, in Oracle's numbering of years. */
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSSSSSSSS", Locale.ROOT);

	private PlsqlLiterals() {
	}

	/**
	 * A day as Oracle's {@code DATE} and {@code TIMESTAMP} literals write it, {@code SYYYY-MM-DD}, with the year in
	 * Oracle's numbering. {@code java.time} counts a year 0, which is 1 BC, and Oracle has none: {@code java.time}'s
	 * year {@code y <= 0} is Oracle's {@code -(1 - y)}, so {@code LocalDate.of(0, 6, 1)} is {@code -0001-06-01}, the
	 * day the core binds for the same value. Written with {@code LocalDate.toString()}, it was a year later, and the
	 * year 0 did not parse; with the pattern {@code yyyy}, which is the year of the era, a BC year lost its sign (#142).
	 */
	static String day(LocalDate date) {
		int year = date.getYear();
		String oracleYear = year > 0 ? String.format(Locale.ROOT, "%04d", year)
				: "-" + String.format(Locale.ROOT, "%04d", 1 - year);
		return oracleYear + String.format(Locale.ROOT, "-%02d-%02d", date.getMonthValue(), date.getDayOfMonth());
	}

	/**
	 * Whether a finite double is beyond the magnitudes a {@code NUMBER} holds, from {@code 1E-130} to just under
	 * {@code 1E+126}: a decimal literal of it is a {@code NUMBER}, which overflowed, {@code PLS-00569}, or became 0, so
	 * it goes as a {@code BINARY_DOUBLE} literal, which only a {@code BINARY_DOUBLE} holds anyway (#357). One within
	 * keeps its decimal, which a {@code NUMBER} takes as it is.
	 */
	private static boolean beyondNumber(double number) {
		double magnitude = Math.abs(number);
		return magnitude >= 1e126 || (magnitude != 0 && magnitude < 1e-130);
	}

	/** {@code NaN} or an infinity, as the constant of {@code BINARY_DOUBLE} or {@code BINARY_FLOAT}. */
	private static String notFinite(double number, String type) {
		return Double.isNaN(number) ? "BINARY_" + type + "_NAN"
				: (number < 0 ? "-" : "") + "BINARY_" + type + "_INFINITY";
	}

	/**
	 * How PL/SQL writes a value of a type the driver names: the type mark of its constructor or qualified expression,
	 * and whether its elements go with named indexes, as those of an {@code INDEX BY} do. Below Oracle 18c, which has no
	 * qualified expressions, a RECORD and an {@code INDEX BY} go by a builder named as the type (#344): a RECORD's
	 * takes its fields as a qualified expression would, and an {@code INDEX BY}'s takes its elements as the nested
	 * table {@code list}, which has a constructor.
	 */
	public record Mark(String name, boolean indexed, List<String> attributeTypes, String list) {

		public Mark(String name, boolean indexed, List<String> attributeTypes) {
			this(name, indexed, attributeTypes, null);
		}

		public Mark(String name, boolean indexed) {
			this(name, indexed, List.of(), null);
		}

		/** Below 18c: an {@code INDEX BY} by its builder, {@code name}, given its elements as the nested table {@code list}. */
		public static Mark built(String name, String list) {
			return built(name, list, null);
		}

		/**
		 * As {@link #built(String, String)}, with its element's type as the dictionary declares it, so that a
		 * {@code BOOLEAN}'s value, which the core binds as a number, is written as {@code TRUE} or {@code FALSE} (#649).
		 */
		public static Mark built(String name, String list, String elementType) {
			return new Mark(name, false, java.util.Collections.singletonList(elementType), list);
		}

		/**
		 * Below 18c, the nested table of keys an {@code INDEX BY}'s builder takes after its elements (#227), declared in
		 * the builders' package, as {@code list} is.
		 */
		String keys() {
			return list.substring(0, list.lastIndexOf('.') + 1) + KEYS;
		}

		/** As {@link #keys()}, for an {@code INDEX BY VARCHAR2}'s keys (#227, phase 3a). */
		String textKeys() {
			return list.substring(0, list.lastIndexOf('.') + 1) + TEXT_KEYS;
		}

		/**
		 * Whether the attribute or the field at {@code index}, from 0, is a BOOLEAN, as the dictionary declares it: an
		 * OBJECT's {@code BOOLEAN}, a RECORD's {@code PL/SQL BOOLEAN} before 23ai. A package collection's mark holds its
		 * element's type alone, at {@code 0}.
		 */
		boolean isBoolean(int index) {
			return index < attributeTypes.size() && attributeTypes.get(index) != null
					&& io.github.rponte.penitent.internal.convert.OracleScalar.isBoolean(attributeTypes.get(index));
		}
	}

	/** The {@link Mark} of each type the driver names, which the dictionary tells. */
	@FunctionalInterface
	public interface TypeMarks {
		Mark of(String driverName) throws SQLException;
	}

	/** A value already written as PL/SQL, such as the constructor of an object type. */
	public record Written(String sql) {
		@Override
		public String toString() {
			return sql;
		}
	}

	/**
	 * A JSON document's text written as PL/SQL, for a {@code VARCHAR2} or a {@code CLOB} given a {@code PlsqlJson}
	 * (#325): matched by document, not by text, as {@code PlsqlJson.equals} compares.
	 */
	public record Document(String sql) {
		@Override
		public String toString() {
			return sql;
		}
	}

	public static String of(Object value) {
		if (value == null) {
			return "NULL";
		}
		if (value instanceof Written written) {
			return written.sql();
		}
		if (value instanceof Document document) {
			return document.sql();
		}
		if (value instanceof BigDecimal decimal) {
			return decimal.toPlainString();
		}
		if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte
				|| value instanceof BigInteger) {
			return value.toString();
		}
		if (value instanceof Double number) {
			if (!Double.isFinite(number)) {
				return notFinite(number, "DOUBLE");
			}
			return beyondNumber(number) ? number + "d" : new BigDecimal(value.toString()).toPlainString();
		}
		if (value instanceof Float number) {
			return Float.isFinite(number) ? new BigDecimal(value.toString()).toPlainString()
					: notFinite(number.doubleValue(), "FLOAT");
		}
		if (value instanceof CharSequence || value instanceof Character) {
			return text(value.toString());
		}
		if (value instanceof Boolean bool) {
			return bool ? "TRUE" : "FALSE";
		}
		if (value instanceof LocalDate date) {
			OracleDatetimeLimits.requireWithin(date);
			return "DATE '" + day(date) + "'";
		}
		if (value instanceof LocalDateTime dateTime) {
			OracleDatetimeLimits.requireWithin(dateTime);
			return "TIMESTAMP '" + day(dateTime.toLocalDate()) + " " + TIME.format(dateTime) + "'";
		}
		if (value instanceof OffsetDateTime dateTime) {
			OracleDatetimeLimits.requireWithin(dateTime);
			return "TIMESTAMP '" + day(dateTime.toLocalDate()) + " " + TIME.format(dateTime) + " "
					+ offset(dateTime.getOffset()) + "'";
		}
		if (value instanceof ZonedDateTime dateTime) {
			OracleDatetimeLimits.requireWithin(dateTime);
			// a region keeps the rules of daylight saving time, which an offset alone would lose
			return "TIMESTAMP '" + day(dateTime.toLocalDate()) + " " + TIME.format(dateTime) + " "
					+ (dateTime.getZone() instanceof ZoneOffset zoneOffset ? offset(zoneOffset) : dateTime.getZone().getId())
					+ "'";
		}
		if (value instanceof Instant instant) {
			return of(instant.atOffset(ZoneOffset.UTC));
		}
		if (value instanceof INTERVALDS interval) {
			return of(OracleIntervalCodec.duration(interval.toBytes()));
		}
		if (value instanceof INTERVALYM interval) {
			return of(OracleIntervalCodec.period(interval.toBytes()));
		}
		if (value instanceof Duration duration) {
			Duration magnitude = duration.abs();
			return String.format(Locale.ROOT, "TO_DSINTERVAL('%s%d %02d:%02d:%02d.%09d')", duration.isNegative() ? "-" : "",
					magnitude.toDays(), magnitude.toHoursPart(), magnitude.toMinutesPart(), magnitude.toSecondsPart(),
					magnitude.toNanosPart());
		}
		if (value instanceof Period period) {
			long months = period.toTotalMonths();
			return String.format(Locale.ROOT, "TO_YMINTERVAL('%s%d-%d')", months < 0 ? "-" : "", Math.abs(months) / 12,
					Math.abs(months) % 12);
		}
		if (value instanceof byte[] bytes) {
			return bytes(bytes);
		}
		if (value instanceof Clob clob) {
			try {
				return text(clob.getSubString(1, Math.toIntExact(clob.length())));
			} catch (SQLException e) {
				throw new IllegalStateException("failed to read a Clob to write it as PL/SQL: " + e.getMessage(), e);
			}
		}
		if (value instanceof Blob blob) {
			try {
				return bytes(blob.getBytes(1, Math.toIntExact(blob.length())));
			} catch (SQLException e) {
				throw new IllegalStateException("failed to read a Blob to write it as PL/SQL: " + e.getMessage(), e);
			}
		}
		throw new IllegalStateException("a " + value.getClass().getName() + " cannot be written as PL/SQL by the mocks");
	}

	/** The most characters a piece of text holds, so that it fits a PL/SQL literal of 32,767 bytes in any charset. */
	private static final int TEXT_PIECE = 8_000;

	/** The most bytes {@code HEXTORAW} takes from one literal, written as two hex digits each. */
	static final int MAX_BYTES = 16_383;

	/**
	 * Text as a PL/SQL literal; above what one literal holds, as {@code TO_CLOB} pieces joined with {@code ||}, which
	 * only a {@code CLOB} takes, and which Oracle 19c, 21c and 23ai compile.
	 */
	private static String text(String text) {
		return text(text, TEXT_PIECE, "", "TO_CLOB");
	}

	/**
	 * Text as a national literal, {@code N'...'}, for an {@code NVARCHAR2}, an {@code NCHAR} or an {@code NCLOB}: as a
	 * plain literal, a text is in the database's character set first, and one of 16,383 characters of three bytes
	 * there, which an {@code NVARCHAR2} holds, failed with {@code ORA-06502} on its way (#215). Above one literal, the
	 * pieces are joined as they are for an {@code NVARCHAR2} or an {@code NCHAR}, which holds them, and as
	 * {@code TO_NCLOB} pieces for an {@code NCLOB}: an {@code NCLOB} assigned to an {@code NVARCHAR2} goes through the
	 * database's character set, and failed the same.
	 */
	static String nationalText(String text, boolean lob) {
		return text(text, NATIONAL_PIECE, "N", lob ? "TO_NCLOB" : "");
	}

	/**
	 * The most characters a piece of national text holds: PL/SQL refuses an {@code N'...'} literal of 8,000
	 * characters {@code 'ã'} or {@code '中'} with {@code PLS-00172}, and takes 5,000, and 16,383 {@code 'a'}s, as if it
	 * spelled each character beyond ASCII in five bytes. Measured on 23ai.
	 */
	private static final int NATIONAL_PIECE = 6_000;

	private static String text(String text, int piece, String prefix, String toLob) {
		if (text.length() <= piece) {
			return prefix + "'" + text.replace("'", "''") + "'";
		}
		StringJoiner pieces = new StringJoiner(" || ");
		int start = 0;
		while (start < text.length()) {
			int end = Math.min(start + piece, text.length());
			// a surrogate pair stays in one piece
			if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
				end--;
			}
			pieces.add(toLob + "(" + prefix + "'" + text.substring(start, end).replace("'", "''") + "')");
			start = end;
		}
		return pieces.toString();
	}

	/** Bytes as {@code HEXTORAW}, which a {@code RAW} and a {@code BLOB} take; above one literal, refused. */
	private static String bytes(byte[] bytes) {
		if (bytes.length > MAX_BYTES) {
			throw new IllegalStateException("a value of " + bytes.length + " bytes cannot be written in a stub yet: a"
					+ " PL/SQL literal holds " + MAX_BYTES + " bytes as hex digits, and a BLOB cannot be joined in an"
					+ " expression; see https://github.com/rponte/penitent/issues/93");
		}
		return "HEXTORAW('" + java.util.HexFormat.of().withUpperCase().formatHex(bytes) + "')";
	}

	/** {@code +hh:mm}, as Oracle reads an offset, also for UTC, which Java writes as {@code Z}. */
	private static String offset(ZoneOffset offset) {
		return offset.equals(ZoneOffset.UTC) ? "+00:00" : offset.getId();
	}

	/**
	 * A value the core encoded for the driver, written as PL/SQL: a {@code Struct} as the constructor of its object
	 * type, or the qualified expression of its RECORD, with the attributes in the type's order, which the core follows
	 * whatever the order of the Java fields; an {@code Array} as the constructor of its collection, or, for an
	 * {@code INDEX BY}, a qualified expression with named indexes from 1, which Oracle 19c requires; and the rest as
	 * literals. Below 18c, a RECORD and an {@code INDEX BY} by their builders instead (see {@link Mark}). {@code marks}
	 * names each type as PL/SQL writes it, owner included, so it resolves in any schema.
	 */
	/** The nested table of keys of each package of builders, below 18c (#227). */
	public static final String KEYS = "PENITENT_KEYS";

	/** The nested table of an {@code INDEX BY VARCHAR2}'s keys, below 18c (#227, phase 3a). */
	public static final String TEXT_KEYS = "PENITENT_TEXT_KEYS";

	public static Written constructor(Object encoded, TypeMarks marks, Connection connection)
			throws SQLException {
		return new Written(write(encoded, marks, connection));
	}

	private static String write(Object value, TypeMarks marks, Connection connection) throws SQLException {
		if (value == null) {
			return "NULL";
		}
		if (value instanceof Struct struct) {
			Mark mark = marks.of(struct.getSQLTypeName());
			Object[] attributes = attributesOf(struct, mark, connection);
			int[] types = new int[attributes.length];
			if (struct instanceof oracle.jdbc.OracleStruct oracle
					&& oracle.getOracleMetaData() instanceof oracle.jdbc.OracleTypeMetaData.Struct described) {
				java.sql.ResultSetMetaData metadata = described.getMetaData();
				for (int i = 0; i < types.length && i < metadata.getColumnCount(); i++) {
					types[i] = metadata.getColumnType(i + 1);
				}
			} else {
				// the core's, held for Oracle 11.2's block, which the driver does not describe: each field's type as the
				// dictionary declares it, so that a national text is written as a national literal (#706)
				for (int i = 0; i < types.length && i < mark.attributeTypes().size(); i++) {
					types[i] = nationalType(mark.attributeTypes().get(i));
				}
			}
			return arguments(mark, attributes, types, marks, connection);
		}
		if (value instanceof OracleArray array) {
			return written(array, marks, connection);
		}
		if (value instanceof io.github.rponte.penitent.internal.binding.LocalArray array) {
			return written(array, marks, connection);
		}
		if (value instanceof io.github.rponte.penitent.internal.driver.IndexByText.Sent sent) {
			return written(sent, marks, connection);
		}
		if (value instanceof Timestamp timestamp) {
			// how the driver hands back a DATE or a TIMESTAMP: as a TIMESTAMP literal, it converts to either one
			return of(timestamp.toLocalDateTime());
		}
		return of(value);
	}

	/**
	 * A collection, an {@code INDEX BY} at its keys, which the core's array holds (#227, #643): the driver gives them
	 * with {@code getJavaMap()}, {@code null} for another collection.
	 */
	private static String written(OracleArray array, TypeMarks marks, Connection connection) throws SQLException {
		// java.sql.Array has the element's type, not its own: the driver's does
		java.util.Map<?, ?> associative = array.getJavaMap();
		java.util.TreeMap<Integer, Object> atKeys = new java.util.TreeMap<>();
		if (associative != null) {
			associative.forEach((key, element) -> atKeys.put(((Number) key).intValue(), element));
		}
		// keys from 1, a List's, written as they were before the core sent any: the builder numbers them so
		boolean fromOne = true;
		int expected = 1;
		for (Integer key : atKeys.keySet()) {
			fromOne &= key == expected++;
		}
		List<?> keys = associative == null || fromOne ? null : new ArrayList<>(atKeys.keySet());
		Object[] elements = associative == null ? (Object[]) array.getArray() : atKeys.values().toArray();
		Mark mark = marks.of(array.getSQLTypeName());
		if (mark.isBoolean(0)) {
			// a collection of BOOLEAN, whose elements the core binds as 1 or 0: PL/SQL's TRUE and FALSE (#558), in an
			// Object[], as the driver's array is of the numbers' class
			elements = java.util.Arrays.copyOf(elements, elements.length, Object[].class);
			for (int i = 0; i < elements.length; i++) {
				if (elements[i] instanceof Number number) {
					elements[i] = number.intValue() != 0;
				}
			}
		}
		int[] types = new int[elements.length];
		java.util.Arrays.fill(types, array.getBaseType());
		return arguments(mark, elements, types, keys, marks, connection);
	}

	/**
	 * A collection a package declares, held by the core where the driver binds none, Oracle 11.2 (#452, #679, #706): its
	 * elements as the core's writers gave them, a RECORD's a {@code LocalStruct}, written as {@link #written(OracleArray,
	 * TypeMarks, Connection)} writes the driver's, an {@code INDEX BY}'s at its keys; a national text's element, which
	 * the array does not type, by the element's type in the dictionary.
	 */
	private static String written(io.github.rponte.penitent.internal.binding.LocalArray array, TypeMarks marks,
			Connection connection) throws SQLException {
		Object[] elements = java.util.Arrays.copyOf((Object[]) array.getArray(), ((Object[]) array.getArray()).length,
				Object[].class);
		Object[] held = array.keys();
		List<?> keys = null;
		if (held != null) {
			boolean fromOne = true;
			for (int i = 0; i < held.length; i++) {
				fromOne &= held[i] instanceof Number number && number.longValue() == i + 1;
			}
			keys = fromOne ? null : java.util.Arrays.asList(held);
		}
		Mark mark = marks.of(array.getBaseTypeName());
		if (mark.isBoolean(0)) {
			for (int i = 0; i < elements.length; i++) {
				if (bitOf(elements[i]) != null) {
					elements[i] = bitOf(elements[i]);
				}
			}
		}
		int[] types = new int[elements.length];
		java.util.Arrays.fill(types, nationalType(mark.attributeTypes().isEmpty() ? null : mark.attributeTypes().get(0)));
		return arguments(mark, elements, types, keys, marks, connection);
	}

	/**
	 * An {@code INDEX BY VARCHAR2} the core encoded (#227, phase 3a): its keys and its values in two {@code DBMS_SQL}
	 * tables, numbered from 1 in the Map's order, each value back to the element's own, a national text's written as a
	 * national literal.
	 */
	private static String written(io.github.rponte.penitent.internal.driver.IndexByText.Sent sent, TypeMarks marks,
			Connection connection) throws SQLException {
		java.util.Map<?, ?> keys = ((OracleArray) sent.keys()).getJavaMap();
		java.util.Map<?, ?> held = ((OracleArray) sent.values()).getJavaMap();
		java.util.TreeMap<Integer, Object> ordered = new java.util.TreeMap<>();
		if (keys != null) {
			keys.forEach((at, key) -> ordered.put(((Number) at).intValue(), key));
		}
		List<Object> keyList = new ArrayList<>(ordered.values());
		Object[] elements = new Object[keyList.size()];
		int i = 0;
		for (Integer at : ordered.keySet()) {
			elements[i++] = sent.held().fromTable(held == null ? null : held.get(at));
		}
		int[] types = new int[elements.length];
		java.util.Arrays.fill(types, sent.held() == io.github.rponte.penitent.internal.driver.IndexByText.Values
				.NATIONAL_TEXTS ? java.sql.Types.NVARCHAR : java.sql.Types.OTHER);
		return arguments(marks.of(sent.type()), elements, types, keyList, marks, connection);
	}

	/**
	 * The constructor or qualified expression of {@code type} with {@code values}, each of the JDBC type in
	 * {@code types} that the driver describes it as: national text, of an {@code NVARCHAR2}, an {@code NCHAR} or an
	 * {@code NCLOB}, as a national literal (#397). As a plain literal, it went through the database's character set
	 * first, which, if not Unicode, turned what it cannot hold into a replacement character: in WE8DEC,
	 * {@code '日本'} became {@code '¿¿'}, so that no stub matched it. An {@code N'...'} literal keeps it, from drivers
	 * 19, 21 and 23, measured on Oracle 12.2 in WE8DEC.
	 */
	private static String arguments(Mark type, Object[] values, int[] types, TypeMarks marks, Connection connection)
			throws SQLException {
		return arguments(type, values, types, null, marks, connection);
	}

	/**
	 * As {@link #arguments(Mark, Object[], int[], TypeMarks, Connection)}, an {@code INDEX BY}'s elements at
	 * {@code keys}, or from 1 if {@code null}; below 18c, its builder takes the keys after the elements (#227).
	 */
	private static String arguments(Mark type, Object[] values, int[] types, List<?> keys, TypeMarks marks,
			Connection connection) throws SQLException {
		StringJoiner joined = new StringJoiner(", ", (type.list() == null ? type.name() : type.list()) + "(", ")");
		for (int i = 0; i < values.length; i++) {
			String national = national(types[i]) ? textOf(values[i]) : null;
			joined.add((type.indexed() ? keyOf(keys == null ? i + 1 : keys.get(i)) + " => " : "") + (national != null
					? nationalText(national, types[i] == java.sql.Types.NCLOB)
					: write(values[i], marks, connection)));
		}
		if (type.list() == null) {
			return joined.toString();
		}
		if (keys == null || keys.isEmpty()) {
			// an empty one has no keys: its builder takes none, whatever their type
			return type.name() + "(" + joined + ")";
		}
		boolean text = !keys.isEmpty() && keys.get(0) instanceof String;
		StringJoiner keyed = new StringJoiner(", ", (text ? type.textKeys() : type.keys()) + "(", ")");
		keys.forEach(key -> keyed.add(keyOf(key)));
		return type.name() + "(" + joined + ", " + keyed + ")";
	}

	/** An {@code INDEX BY}'s key as PL/SQL writes it: a number, or a text's literal (#227). */
	private static String keyOf(Object key) {
		return key instanceof String text ? of(text) : String.valueOf(key);
	}

	/** Whether a value of the JDBC type {@code type} is national text. */
	private static boolean national(int type) {
		return type == java.sql.Types.NVARCHAR || type == java.sql.Types.NCHAR || type == java.sql.Types.NCLOB;
	}

	/** {@code value} as text, read whole from a {@code Clob}; {@code null} for a value that is not text. */
	private static String textOf(Object value) throws SQLException {
		if (value instanceof java.sql.Clob clob) {
			return clob.getSubString(1, Math.toIntExact(clob.length()));
		}
		return value instanceof String text ? text : null;
	}

	/**
	 * The attributes of {@code struct} as the writer takes them. The driver hands an attribute in its own types where
	 * the core reads Java ones: a {@code TIMESTAMP WITH TIME ZONE} or {@code WITH LOCAL TIME ZONE} becomes a
	 * {@code ZonedDateTime}, from its bytes, as the core reads it, since driver 19 has no method for it; and a
	 * {@code BOOLEAN}, which the core binds as {@code 1} or {@code 0}, becomes {@code TRUE} or {@code FALSE}, from the
	 * attribute's type in the dictionary, since the driver's metadata calls it a {@code NUMBER}.
	 */
	private static Object[] attributesOf(Struct struct, Mark mark, Connection connection) throws SQLException {
		Object[] attributes = struct.getAttributes();
		for (int i = 0; i < attributes.length; i++) {
			Object value = attributes[i];
			if (value instanceof oracle.sql.TIMESTAMPTZ zoned) {
				attributes[i] = OracleTimeZoneCodec.decodeTimestampTz(zoned.toBytes());
			} else if (value instanceof oracle.sql.TIMESTAMPLTZ local) {
				attributes[i] = OracleTimeZoneCodec.decodeTimestampLtz(local.toBytes(),
						OracleTimeZoneCodec.databaseZone(connection), OracleTimeZoneCodec.sessionZone(connection));
			} else if (mark.isBoolean(i) && bitOf(value) != null) {
				attributes[i] = bitOf(value);
			}
		}
		return attributes;
	}

	/**
	 * The JDBC type a value of the dictionary's {@code type} is written by: a national text's, {@code NVARCHAR} or
	 * {@code NCLOB}, as a national literal; {@code OTHER} for the rest, written by its Java class.
	 */
	private static int nationalType(String type) {
		if (type == null) {
			return java.sql.Types.OTHER;
		}
		String base = type.replaceAll("\\(.*", "").trim();
		return "NCLOB".equals(base) ? java.sql.Types.NCLOB
				: "NVARCHAR2".equals(base) || "NCHAR".equals(base) ? java.sql.Types.NVARCHAR : java.sql.Types.OTHER;
	}

	/**
	 * A {@code BOOLEAN}'s value as the core binds it where the driver binds none: {@code 1} or {@code 0}, a number, or,
	 * held for Oracle 11.2's block, the text {@code "1"} or {@code "0"} (#452, #706); {@code null} for any other value.
	 */
	private static Boolean bitOf(Object value) {
		if (value instanceof Number number) {
			return number.intValue() != 0;
		}
		if ("1".equals(value) || "0".equals(value)) {
			return "1".equals(value);
		}
		return null;
	}

	/**
	 * The parts of a name the driver gives, each with its exact case and without quotes: {@code SCHEMA.TYPE},
	 * {@code SCHEMA.PACKAGE.TYPE}, or, from driver 23, {@code "SCHEMA"."PACKAGE.TYPE"}, whose second part holds two.
	 * The {@code %ROWTYPE} the driver may keep at the end of a table's name is dropped.
	 */
	public static List<String> parts(String driverName) {
		List<String> parts = new ArrayList<>();
		StringBuilder part = new StringBuilder();
		boolean quoted = false;
		for (char c : driverName.toCharArray()) {
			if (c == '"') {
				quoted = !quoted;
			} else if (c == '.' && !quoted) {
				parts.add(part.toString());
				part.setLength(0);
			} else {
				part.append(c);
			}
		}
		parts.add(part.toString());
		List<String> split = new ArrayList<>();
		for (String each : parts) {
			split.addAll(List.of(each.split("\\.")));
		}
		String last = split.get(split.size() - 1);
		if (last.toUpperCase(Locale.ROOT).endsWith("%ROWTYPE")) {
			split.set(split.size() - 1, last.substring(0, last.length() - "%ROWTYPE".length()));
		}
		return split;
	}

	/**
	 * Every way to read a name the driver gives as an owner, a type and, between them, a package. Every driver writes
	 * a quoted name that holds a dot without its quotes, {@code SHOP.Dot.Crate_T} for {@code "Dot.Crate_T"}, as it
	 * writes {@code SHOP.FREIGHTS.CRATE_T} for a type of a package: only the dictionary tells where the parts end.
	 */
	public static List<List<String>> readings(String driverName) {
		String name = driverName.replace("\"", "");
		if (name.toUpperCase(Locale.ROOT).endsWith("%ROWTYPE")) {
			name = name.substring(0, name.length() - "%ROWTYPE".length());
		}
		String[] atoms = name.split("\\.", -1);
		List<List<String>> readings = new ArrayList<>();
		for (int i = 1; i < atoms.length; i++) {
			readings.add(List.of(joined(atoms, 0, i), joined(atoms, i, atoms.length)));
			for (int j = i + 1; j < atoms.length; j++) {
				readings.add(List.of(joined(atoms, 0, i), joined(atoms, i, j), joined(atoms, j, atoms.length)));
			}
		}
		return readings;
	}

	private static String joined(String[] atoms, int from, int to) {
		return String.join(".", java.util.Arrays.asList(atoms).subList(from, to));
	}

	/** {@code parts} joined by dots, each in quotes, keeping its case. */
	public static String quoted(List<String> parts) {
		StringJoiner quoted = new StringJoiner(".");
		parts.forEach(part -> quoted.add("\"" + part + "\""));
		return quoted.toString();
	}
}
