package io.github.rponte.penitent.internal.binding;

import java.lang.reflect.Constructor;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.binding.JavaProperties.Assignment;
import io.github.rponte.penitent.internal.binding.JavaProperties.JavaProperty;
import io.github.rponte.penitent.internal.convert.Direction;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.SqlTypes;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.metadata.RoutineValidation;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.metadata.CompositeType;

/**
 * The binding between a Java type and the rows of a {@code REF CURSOR}, matched by column name.
 *
 * <p>It is a sibling of {@link TypeBinding} and differs in one point that decides everything else:
 * the source of truth is not the dictionary but the {@link ResultSetMetaData}. The dictionary does
 * not say which columns a cursor returns, because that lives in the routine's body, not in its
 * signature. Hence validation happens on the first row read, not when the proxy is built.
 *
 * <p>A practical consequence: the cursor may name the same thing differently from the composite
 * type. {@code OrderItem.description} is {@code DESCRIPTION} in the record and
 * {@code ORDER_ITEM_DESCRIPTION} in the column, which is why {@link PlsqlAttr} accepts several
 * names.
 *
 * <p>An OBJECT column lands in a {@code record} or JavaBean property through {@link TypeBinding}, and a
 * cursor of a scalar, such as {@code List<String>}, is read from its only column. A nested cursor column, of a
 * {@code CURSOR(...)} expression, lands in a {@code List} property, its rows read by a binding of the element type,
 * while the parent's row is current, and closed once read (#121).
 */
public final class CursorBinding {

	/**
	 * Where the binding of an OBJECT column comes from: the proxy's cache, the same one parameters and
	 * return values use, so that a type is read from the dictionary once.
	 */
	@FunctionalInterface
	public interface Bindings {
		TypeBinding of(Class<?> javaType, CompositeType type, Connection connection);
	}

	/** {@code OracleTypes.CURSOR}, the type code of a nested cursor column. */
	private static final int ORACLE_CURSOR = -10;

	private final Class<?> javaType;
	private final Map<String, JavaProperty> properties;
	private final Constructor<?> recordConstructor;
	private final PlsqlConverters converters;
	private final Bindings bindings;

	private CursorBinding(Class<?> javaType, Map<String, JavaProperty> properties,
			Constructor<?> recordConstructor, PlsqlConverters converters, Bindings bindings) {
		this.converters = converters;
		this.javaType = javaType;
		this.properties = properties;
		this.recordConstructor = recordConstructor;
		this.bindings = bindings;
	}

	public static CursorBinding of(Class<?> javaType, PlsqlConverters converters, Bindings bindings) {
		if (ScalarCodec.isScalar(javaType)) {
			return new CursorBinding(javaType, Map.of(), null, converters, bindings);
		}
		return new CursorBinding(javaType, JavaProperties.of(javaType),
				javaType.isRecord() ? JavaProperties.canonicalConstructor(javaType) : null, converters, bindings);
	}

	/**
	 * Reads the whole cursor. Columns that no property claims are <b>ignored</b>, unlike what happens
	 * with a composite type: a cursor often carries working columns (keys, counters) that are not part
	 * of what one wants to map, and requiring full coverage would force declaring useless fields. What
	 * is not tolerated is the opposite, no column matching at all, because then the mapping is wrong
	 * and the result would be a list of empty objects.
	 *
	 * <p>A scalar element, or one with a converter, has no properties to match: it is read from the
	 * only column, and a cursor with more than one is an error, since there would be no telling which.
	 *
	 * @param literals the {@code @PlsqlBoolean} of a {@code Boolean} element, from the method, or {@code null}
	 * @param converter the converter of the element, or {@code null}
	 */
	public List<Object> readAll(ResultSet rs, Connection connection, PlsqlBoolean literals, AppliedConverter converter)
			throws SQLException {
		// a JDK type, as a LocalTime, is a scalar to refuse by its column, not a bean of its getters (#204)
		if (converter != null || ScalarCodec.isScalar(javaType) || isJdkScalar(javaType)) {
			return readScalars(rs, connection, literals, converter);
		}
		ResultSetMetaData metadata = rs.getMetaData();
		List<Column> columns = new ArrayList<>();
		List<String> ignored = new ArrayList<>();
		// nested cursors no property claims: the server opens one for every row, read or not, until it is closed
		List<Integer> unclaimedCursors = new ArrayList<>();

		for (int i = 1; i <= metadata.getColumnCount(); i++) {
			String label = metadata.getColumnLabel(i);
			JavaProperty property = properties.get(JavaProperties.key(label));
			if (property == null) {
				ignored.add(label);
				if (isNestedCursor(metadata, i)) {
					unclaimedCursors.add(i);
				}
			} else {
				columns.add(new Column(i, property));
			}
		}

		if (columns.isEmpty()) {
			throw new PlsqlMappingException(javaType.getSimpleName()
					+ " matches no cursor column: " + ignored
					+ ". Available properties: " + properties.keySet()
					+ ". Use @PlsqlAttr to declare the column name.");
		}
		// nested cursors a List property reads, each with the binding of its element type (#121)
		Map<Integer, CursorBinding> children = new java.util.HashMap<>();
		// the plan of the columns, as the cursor opens, which each row then only reads by (#598)
		AppliedConverter[] applieds = new AppliedConverter[columns.size()];
		OracleType[] types = new OracleType[columns.size()];
		int[] codes = new int[columns.size()];
		String[] labels = new String[columns.size()];
		String[] jsonProblems = new String[columns.size()];
		for (int i = 0; i < columns.size(); i++) {
			Column column = columns.get(i);
			JavaProperty property = column.property();
			AppliedConverter applied = ConverterLookup.find(converters, property.annotation(PlsqlConvert.class),
					property.type(), property.elementType(), javaType.getSimpleName() + "." + property.name());
			applieds[i] = applied;
			labels[i] = metadata.getColumnLabel(column.index());
			String what = javaType.getSimpleName() + "." + property.name() + ": cursor column " + labels[i];
			if (isNestedCursor(metadata, column.index())) {
				requireList(property, applied, what);
				children.put(column.index(), CursorBinding.of(property.elementType(), converters, bindings));
				continue;
			}
			types[i] = requireReadable(metadata, column.index(), applied == null || applied.elementWise()
					? property.type() : applied.databaseType(), what, applied == null ? property.genericType() : null);
			codes[i] = metadata.getColumnType(column.index());
			// refused as a row is read, as before: a cursor with no rows passes
			String problem = applied == null && codes[i] == SqlTypes.JSON
					? JsonCodec.typeArgumentProblem(property.genericType()) : null;
			jsonProblems[i] = problem == null ? null : javaType.getSimpleName() + "." + property.name()
					+ ": cursor column " + labels[i] + " is Oracle's JSON type, " + problem;
		}
		java.util.Set<String> claimed = new java.util.HashSet<>();
		columns.forEach(column -> claimed.add(column.property().name()));
		List<String> unclaimed = JavaProperties.unclaimed(properties, claimed);
		if (!unclaimed.isEmpty()) {
			// columns no property claims are tolerated; a property no column fills would come back null, as if read
			throw new PlsqlMappingException(javaType.getSimpleName() + " has "
					+ (unclaimed.size() == 1 ? "a property" : "properties") + " that no column of the cursor has: "
					+ unclaimed.stream().map(n -> javaType.getSimpleName() + "." + n).toList()
					+ ", which would come back null, as if read. Map it to a column with @PlsqlAttr, or mark it"
					+ " @PlsqlTransient if it is the application's own. Columns: " + columnLabels(metadata));
		}

		List<Integer> nestedCursors = new ArrayList<>(children.keySet());
		nestedCursors.addAll(unclaimedCursors);
		java.util.Collections.sort(nestedCursors);
		if (!nestedCursors.isEmpty()) {
			boundNestedCursors(rs);
		}
		// as the cursor opens, which is when its columns are known: a literal's blanks (#554), and each column's flag,
		// by its type (#457)
		BooleanStrategy[] conversions = new BooleanStrategy[columns.size()];
		for (int i = 0; i < columns.size(); i++) {
			Column column = columns.get(i);
			PlsqlBoolean declared = column.property().annotation(PlsqlBoolean.class);
			String blanks = BooleanStrategy.blanksRefusal(declared);
			if (blanks != null) {
				throw new PlsqlMappingException(column.property().name() + ": " + blanks);
			}
			// a nested cursor's own columns resolve theirs as it opens
			conversions[i] = children.containsKey(column.index()) ? null
					: flagOf(metadata, column.index(), declared, column.property().name() + ": ");
		}
		List<Object> rows = new ArrayList<>();
		while (next(rs, nestedCursors, !children.isEmpty(), metadata, rows.size())) {
			List<Assignment> assignments = new ArrayList<>(columns.size());
			for (int i = 0; i < columns.size(); i++) {
				Column column = columns.get(i);
				JavaProperty property = column.property();
				String label = labels[i];
				CursorBinding child = children.get(column.index());
				try {
					assignments.add(new JavaProperties.SimpleAssignment(property.name(), property.writer(),
							child != null
									? readNested(rs, column.index(), label, property, child, applieds[i], connection)
									: decode(rs, column.index(), property, conversions[i], applieds[i], types[i],
											codes[i], jsonProblems[i], connection)));
				} catch (ScalarCodec.ConversionException e) {
					throw new ScalarCodec.ConversionException("cursor column " + label + ": " + e.getMessage(), e);
				}
			}
			rows.add(JavaProperties.instantiate(javaType, recordConstructor, assignments));
			closeNestedCursors(rs, unclaimedCursors);
		}
		return rows;
	}

	/**
	 * A {@code List} property's nested cursor, read while the parent's row is current, and closed once read, on success
	 * and on failure: the server opens one for each row, read or not, until it is closed (#121). Oracle never hands a
	 * {@code NULL} one, measured: a {@code CASE} or an {@code NVL} around {@code CURSOR(...)} fails with
	 * {@code ORA-22902}, and a function's {@code NULL} cursor in the select list with {@code ORA-01001}. A child with no
	 * rows is an empty list. A refusal of the child's rows names the parent's column first.
	 */
	private Object readNested(ResultSet rs, int column, String label, JavaProperty property, CursorBinding child,
			AppliedConverter applied, Connection connection) throws SQLException {
		if (!(rs.getObject(column) instanceof ResultSet nested)) {
			return new ArrayList<>();
		}
		try (ResultSet rows = nested) {
			return child.readAll(rows, connection, property.annotation(PlsqlBoolean.class), applied);
		} catch (ScalarCodec.ConversionException e) {
			// the loop names the column, as for any other
			throw e;
		} catch (PlsqlMappingException e) {
			throw new PlsqlMappingException(javaType.getSimpleName() + "." + property.name() + ": cursor column "
					+ label + ": " + e.getMessage(), e);
		}
	}

	/**
	 * A nested cursor's property: a {@code List} of a type, its rows mapped as a cursor's are, with a converter of its
	 * elements if any. Anything else is refused before any row is read: an {@code Object} or a {@code ResultSet} got the
	 * driver's own, closed by the time the call returned (#389).
	 */
	private static void requireList(JavaProperty property, AppliedConverter applied, String what) {
		if (property.type() != List.class || property.elementType() == null
				|| (applied != null && !applied.elementWise())) {
			throw new PlsqlMappingException(what + " is a nested cursor, CURSOR(...), which Penitent reads only into a"
					+ " List: declare it as a List of a record, a JavaBean or a scalar, its rows mapped as a cursor's"
					+ " are");
		}
	}

	/**
	 * Turns driver 23's fetch size tuning off for this cursor, at the fetch size it has, before its first row (#401).
	 * Tuning on, the default since driver 23, a cursor PL/SQL opened held its nested cursors past their close against
	 * 21c, 23ai and 26ai: {@code ORA-01000} after about 30 rows with Oracle's default {@code OPEN_CURSORS}, 50, or with
	 * two cursor columns at 300. A fetch size set on the cursor's statement turns the tuning off, as Oracle's
	 * {@code OracleConnection} says for {@code oracle.jdbc.fetchSizeTuning}; set on the {@code ResultSet}, it does not.
	 * Measured: 1200 rows, at most 13 cursors open with one cursor column and 23 with two. Other cursors keep the
	 * tuning; drivers before 23 have none.
	 */
	private static void boundNestedCursors(ResultSet rs) throws SQLException {
		java.sql.Statement statement = rs.getStatement();
		if (statement != null) {
			int fetchSize = rs.getFetchSize();
			statement.setFetchSize(fetchSize > 0 ? fetchSize : DEFAULT_ROW_PREFETCH);
		}
	}

	/** The driver's {@code defaultRowPrefetch}, for a cursor that tells no fetch size of its own. */
	private static final int DEFAULT_ROW_PREFETCH = 10;

	/**
	 * The next row; or, where the cursor has nested cursors no property reads and the session ran out of cursors
	 * all the same, {@code ORA-01000}, a refusal naming them and the way out (#401): about the fetch size times the
	 * nested cursor columns are open at once, each row fetched ahead opening its own, so a fetch size large against
	 * {@code OPEN_CURSORS} fails at the first fetch. Measured with {@code OPEN_CURSORS} at 50: one column passes at
	 * 47 rows a fetch and fails at 48, two pass at 20 and fail at 30. The refusal says the fetch size (#407).
	 */
	private boolean next(ResultSet rs, List<Integer> nestedCursors, boolean anyRead, ResultSetMetaData metadata,
			int read) throws SQLException {
		try {
			return rs.next();
		} catch (SQLException e) {
			if (nestedCursors.isEmpty() || !outOfCursors(e)) {
				throw e;
			}
			List<String> labels = new ArrayList<>();
			for (int column : nestedCursors) {
				labels.add(metadata.getColumnLabel(column));
			}
			// what Penitent knows for sure: OPEN_CURSORS itself takes privileges an application seldom has (#407)
			int fetchSize = rs.getFetchSize() > 0 ? rs.getFetchSize() : DEFAULT_ROW_PREFETCH;
			boolean one = labels.size() == 1;
			if (anyRead) {
				// a column read into a List cannot be left out: the ways out are fewer rows a fetch, or other SQL
				throw new PlsqlMappingException("a cursor of " + javaType.getSimpleName() + " has " + (one
						? "a column that is a nested cursor, " : "columns that are nested cursors, ") + labels
						+ ", CURSOR(...): the database opens one " + (one ? "" : "of each ") + "for each row it sends,"
						+ " and this cursor fetches " + fetchSize + " rows at a time, so about "
						+ fetchSize * labels.size() + " open at once, past the session's OPEN_CURSORS, the database's"
						+ " limit, ORA-01000, after " + read + " rows. Fetch fewer rows at a time, as with a lower"
						+ " oracle.jdbc.defaultRowPrefetch, or return the child rows from a cursor of their own, with"
						+ " their parent's key, or aggregate them, as with JSON_ARRAYAGG, and read the text as a String"
						+ " or a PlsqlJson", e);
			}
			throw new PlsqlMappingException("a cursor of " + javaType.getSimpleName() + " has " + (one
					? "a column that is a nested cursor, " : "columns that are nested cursors, ") + labels
					+ ", CURSOR(...), which no property reads: the database opens one " + (one ? "" : "of each ")
					+ "for each row it sends, and this cursor fetches " + fetchSize + " rows at a time, so about "
					+ fetchSize * labels.size() + " open at once, past the session's OPEN_CURSORS, the database's"
					+ " limit, ORA-01000, after " + read + " rows. Leave the " + (one ? "column" : "columns")
					+ " out of the cursor, aggregate " + (one ? "its" : "their") + " rows, as with JSON_ARRAYAGG,"
					+ " and read the text as a String or a PlsqlJson, or fetch fewer rows at a time, as with a lower"
					+ " oracle.jdbc.defaultRowPrefetch", e);
		}
	}

	/** Whether the failure is {@code ORA-01000}, alone or under {@code ORA-00604}, as recursive SQL reports it. */
	private static boolean outOfCursors(SQLException failure) {
		for (Throwable t = failure; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && (sql.getErrorCode() == 1000
					|| String.valueOf(sql.getMessage()).contains("ORA-01000"))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Closes the row's nested cursors of {@code columns}, which no property reads. The server opens each one as the
	 * row is fetched, read or not, until it is closed or its parent is: left open, a cursor of more rows than the
	 * session's {@code OPEN_CURSORS} failed with {@code ORA-01000}. Closing costs no round trip: the driver sends it
	 * with the next fetch (#401).
	 */
	private static void closeNestedCursors(ResultSet rs, List<Integer> columns) throws SQLException {
		for (int column : columns) {
			if (rs.getObject(column) instanceof ResultSet child) {
				child.close();
			}
		}
	}

	/**
	 * A column Penitent does not read into {@code type}, refused by the column's type, as the cursor opens, with rows or
	 * none: an {@code XMLTYPE} (#386), a collection (#409), a nested cursor outside a {@code List} (#389), and a text
	 * column read into a date or a time (#199), whose format is the developer's to know. The column's type, which
	 * reads it (#598).
	 */
	private OracleType requireReadable(ResultSetMetaData metadata, int column, Class<?> type, String what,
			java.lang.reflect.Type declared) throws SQLException {
		if (isXmlType(metadata, column)) {
			// before, a NoClassDefFoundError without Oracle's XML jars, and an XMLType's toString() with them (#386)
			String label = metadata.getColumnLabel(column);
			throw new PlsqlMappingException(what + " is " + io.github.rponte.penitent.internal.metadata
					.RoutineValidation.XML_TYPE + ": select its text, as in XMLSERIALIZE(DOCUMENT " + label
					+ " AS CLOB) AS " + label + ", or t." + label + ".getClobVal() AS " + label + ", and read it as a"
					+ " String");
		}
		if (metadata.getColumnType(column) == java.sql.Types.ARRAY) {
			// a nested table or a VARRAY, which #408 would read: before, an Object got the driver's oracle.sql.ARRAY,
			// another type was refused naming a JDK proxy, and a List at the first row only, an empty cursor passing
			// (#409)
			throw new PlsqlMappingException(what + " is a collection, " + metadata.getColumnTypeName(column)
					+ ", which Penitent does not read from a cursor yet: select its elements as rows of their own, with"
					+ " TABLE() and their parent's key, or return it as an attribute of an OBJECT column");
		}
		if (isNestedCursor(metadata, column)) {
			// a one-column cursor's element: before, an Object or a ResultSet got the driver's own, closed by the time
			// the call returned (#389)
			throw new PlsqlMappingException(what + " is a nested cursor, CURSOR(...), which Penitent reads only into a"
					+ " List property of a record or a JavaBean: declare the cursor's rows as one, with a List of the"
					+ " child rows' type");
		}
		if (type == Object.class) {
			// a property's, as Object or a type variable, or a one-column cursor's element, as List<Object>
			throw new PlsqlMappingException(what + " is " + objectRefusal(metadata, column,
					declared == null ? null : RoutineValidation.isObject(declared) ? declared : Object.class));
		}
		OracleScalar source = OracleScalar.of(metadata.getColumnTypeName(column));
		// a type Penitent does not carry, refused by the column's type (#206)
		String unknown = TextConversions.unknownRefusal(source, type, ConverterLookup.javaTypes(converters));
		if (unknown != null) {
			throw new PlsqlMappingException(what + " is " + unknown);
		}
		OracleType resolved = OracleType.of(source);
		String refusal = resolved.refusal(type, Direction.READ);
		if (refusal != null) {
			throw new PlsqlMappingException(what + " is " + refusal);
		}
		return resolved;
	}

	/**
	 * Why a column is refused in an {@code Object}, a property's or a one-column cursor's {@code List<Object>}, by the
	 * column's type, after "is" (#441): the driver's value, as a {@code java.sql.Date} for a {@code DATE} or a
	 * {@code Struct} for an OBJECT, is not Penitent's to hand out.
	 */
	private static String objectRefusal(ResultSetMetaData metadata, int column, java.lang.reflect.Type declared)
			throws SQLException {
		// no property: a one-column cursor's element
		boolean element = declared == null;
		String name = metadata.getColumnTypeName(column);
		if (metadata.getColumnType(column) == java.sql.Types.STRUCT) {
			return name + ", " + (element ? "a composite type; declare List of its record or JavaBean, not List<Object>"
					: RoutineValidation.compositeNotObject(declared));
		}
		if ("JSON".equals(name)) {
			return "Oracle's JSON type; " + (element ? RoutineValidation.JSON_NOT_OBJECT.replace(", not Object",
					", as the List's element, not Object") : RoutineValidation.JSON_NOT_OBJECT);
		}
		// as the driver names an interval's column
		String type = switch (name) {
			case "INTERVALDS" -> "INTERVAL DAY TO SECOND";
			case "INTERVALYM" -> "INTERVAL YEAR TO MONTH";
			default -> name;
		};
		OracleScalar scalar = OracleScalar.of(type);
		return element ? RoutineValidation.articled(type) + ", " + RoutineValidation.elementNotObject(scalar, "List<Object>")
				: RoutineValidation.scalarNotObject(type, scalar, declared);
	}

	/**
	 * Whether the column is Oracle's {@code XMLTYPE}, which the driver describes as {@code SYS.XMLTYPE}, of
	 * {@code OPAQUE}'s type code, 2007.
	 */
	private static boolean isXmlType(ResultSetMetaData metadata, int column) throws SQLException {
		String name = metadata.getColumnTypeName(column);
		return name != null && (name.equals("SYS.XMLTYPE") || name.equals("XMLTYPE"));
	}

	/**
	 * Whether the column is a cursor, of a {@code CURSOR(...)} expression, which the driver describes as
	 * {@code REFCURSOR}, of type code -10.
	 */
	private static boolean isNestedCursor(ResultSetMetaData metadata, int column) throws SQLException {
		return metadata.getColumnType(column) == ORACLE_CURSOR
				|| "REFCURSOR".equals(metadata.getColumnTypeName(column));
	}

	private static boolean isJdkScalar(Class<?> type) {
		String name = type.getName();
		return (name.startsWith("java.") || name.startsWith("javax.")) && !java.util.Collection.class.isAssignableFrom(type)
				&& !java.util.Map.class.isAssignableFrom(type) && !type.isArray();
	}

	private static List<String> columnLabels(ResultSetMetaData metadata) throws SQLException {
		List<String> labels = new ArrayList<>();
		for (int i = 1; i <= metadata.getColumnCount(); i++) {
			labels.add(metadata.getColumnLabel(i));
		}
		return labels;
	}

	private List<Object> readScalars(ResultSet rs, Connection connection, PlsqlBoolean literals,
			AppliedConverter converter) throws SQLException {
		ResultSetMetaData metadata = rs.getMetaData();
		if (metadata.getColumnCount() != 1) {
			List<String> labels = new ArrayList<>();
			for (int i = 1; i <= metadata.getColumnCount(); i++) {
				labels.add(metadata.getColumnLabel(i));
			}
			throw new PlsqlMappingException("a cursor of " + javaType.getSimpleName()
					+ " is read from its only column, but this one has " + labels.size() + ": " + labels
					+ ". Select a single column, or declare a record or JavaBean, matched by column name");
		}
		String label = metadata.getColumnLabel(1);
		Class<?> asked = converter == null ? javaType : converter.databaseType();
		// read by its type, with its code, kept as the cursor opens (#598)
		OracleType type = requireReadable(metadata, 1, asked, "cursor column " + label, null);
		int code = metadata.getColumnType(1);
		BooleanStrategy conversion = flagOf(metadata, 1, literals, "");
		List<Object> rows = new ArrayList<>();
		while (rs.next()) {
			Object raw = type.read(rs, 1, asked, code);
			try {
				rows.add(converter == null
						? type.received(raw, javaType, conversion, connection)
						: converter.fromDatabase(type.received(raw, converter.databaseType(), conversion,
								connection)));
			} catch (ScalarCodec.ConversionException e) {
				throw new ScalarCodec.ConversionException("cursor column " + label + ": " + e.getMessage(), e);
			}
		}
		return rows;
	}

	/**
	 * A column is always a single value, so there is no per-element converter here. An OBJECT column
	 * comes as a {@link Struct}, which carries its own type name, {@code SCHEMA.TYPE}: the dictionary
	 * does the rest, as for an OBJECT parameter.
	 */
	private Object decode(ResultSet rs, int column, JavaProperty property, BooleanStrategy conversion,
			AppliedConverter applied, OracleType type, int code, String jsonProblem, Connection connection)
			throws SQLException {
		if (jsonProblem != null) {
			throw new PlsqlMappingException(jsonProblem);
		}
		Object raw = type.read(rs, column,
				applied == null || applied.elementWise() ? property.type() : applied.databaseType(), code);
		if (applied == null && raw instanceof Struct struct && JavaProperties.isComposite(property.type())) {
			return bindings.of(property.type(), objectTypeOf(struct), connection).fromStruct(struct, connection);
		}
		if (applied == null || applied.elementWise()) {
			return type.received(raw, property.type(), conversion, connection);
		}
		return applied.fromDatabase(type.received(raw, applied.databaseType(), conversion, connection));
	}

	/** Only an OBJECT can be a column: a RECORD or {@code %ROWTYPE} does not exist in SQL. */
	private static CompositeType objectTypeOf(Struct struct) throws SQLException {
		String qualified = struct.getSQLTypeName();
		int dot = qualified.indexOf('.');
		String schema = qualified.substring(0, dot);
		String name = qualified.substring(dot + 1);
		return new CompositeType(CompositeType.Kind.OBJECT, schema, null, name, name);
	}

	/**
	 * The conversion of a column's flag, by its type, as the cursor opens (#457): a number's literal that is not a
	 * number refused then, before any row, {@code what} naming the property, rather than as each row is read.
	 */
	private static BooleanStrategy flagOf(ResultSetMetaData metadata, int column, PlsqlBoolean literals, String what)
			throws SQLException {
		String type = metadata.getColumnTypeName(column);
		try {
			return BooleanStrategy.of(type, literals);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(what + "the cursor's column " + metadata.getColumnLabel(column) + " is "
					+ type + ", and " + e.getMessage(), e);
		}
	}

	private record Column(int index, JavaProperty property) {
	}
}
