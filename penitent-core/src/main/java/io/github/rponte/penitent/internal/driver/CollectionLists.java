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
	 * What a value is, as the lists carry it: a scalar of a kind; a RECORD, by its fields; a collection, by its count,
	 * {@code -1} for {@code NULL}, and its elements; or what no list holds, as an OBJECT or a {@code LOB}, which
	 * {@code what} says.
	 */
	public sealed interface Node permits Scalar, Record, ObjectType, Collection, Unheld {
	}

	/** A scalar of {@code kind}. */
	public record Scalar(Kind kind) implements Node {
	}

	/**
	 * A RECORD: {@code typeName} as a {@code Struct} of it is named; {@code names} its fields', in quotes, as PL/SQL
	 * names them; {@code fields} theirs, in the order of the type.
	 */
	public record Record(String typeName, List<String> names, List<Node> fields) implements Node {
		public Record {
			names = List.copyOf(names);
			fields = List.copyOf(fields);
		}
	}

	/**
	 * An OBJECT, by its attributes and whether it is {@code NULL}: {@code type} as PL/SQL calls its constructor, with
	 * every attribute {@code NULL}, before its attributes are set; {@code names} and {@code fields} its attributes'.
	 */
	public record ObjectType(String type, List<String> names, List<Node> fields) implements Node {
		public ObjectType {
			names = List.copyOf(names);
			fields = List.copyOf(fields);
		}
	}

	/**
	 * A {@code TABLE OF} or a {@code VARRAY}: {@code type} as PL/SQL names it and calls its constructor; or an
	 * {@code INDEX BY}, whose {@code key}, {@link Kind#NUMBER} or {@link Kind#TEXT}, each element crosses with (#679).
	 */
	public record Collection(String type, Node element, Kind key, String indexBy) implements Node {
		public Collection(String type, Node element) {
			this(type, element, null, null);
		}
	}

	/** What no list holds, {@code what} saying what it is and where. */
	public record Unheld(String what) implements Node {
	}

	/** The first of {@code node} that no list holds, at any depth, or {@code null}. */
	public static Unheld unheld(Node node) {
		if (node instanceof Unheld u) {
			return u;
		}
		if (node instanceof Collection c) {
			return unheld(c.element());
		}
		List<Node> fields = node instanceof Record r ? r.fields()
				: node instanceof ObjectType o ? o.fields() : List.of();
		return fields.stream().map(CollectionLists::unheld).filter(java.util.Objects::nonNull).findFirst()
				.orElse(null);
	}

	/** Whether {@code node} holds a collection, at any depth. */
	public static boolean holdsCollection(Node node) {
		return node instanceof Collection
				|| node instanceof Record r && r.fields().stream().anyMatch(CollectionLists::holdsCollection)
				|| node instanceof ObjectType o && o.fields().stream().anyMatch(CollectionLists::holdsCollection);
	}

	/** The tree with its lists: each scalar's first, each collection's number and its count's list. */
	private sealed interface Laid permits LaidScalar, LaidRecord, LaidObject, LaidCollection {
	}

	private record LaidScalar(Kind kind, int first) implements Laid {
	}

	private record LaidRecord(String typeName, List<String> names, List<Laid> fields) implements Laid {
	}

	private record LaidObject(String type, int present, List<String> names, List<Laid> fields) implements Laid {
	}

	/** A collection laid: {@code keys} its keys' list, an {@code INDEX BY}'s, or -1. */
	private record LaidCollection(String type, int id, int count, Kind key, String indexBy, int keys, Laid element)
			implements Laid {
	}

	/** The level the variable itself is at, one value in each of its lists, at index 1. */
	private static final int TOP = -1;

	private final String type;
	private final String what;
	private final Laid root;
	private final List<Lane> lanes = new ArrayList<>();
	/** The lists by the level they are indexed at: a collection's number, or {@link #TOP}. */
	private final java.util.Map<Integer, List<Integer>> levels = new java.util.HashMap<>();
	private int collections;
	private final List<LaidCollection> laidCollections = new ArrayList<>();

	/**
	 * @param type the argument's type, as PL/SQL declares a variable of it
	 * @param node the argument: a collection, or a RECORD that holds one; nothing in it {@link Unheld}
	 * @param what the argument, as a refusal names it: {@code P_VALUE of OWNER.PKG.F}
	 */
	public CollectionLists(String type, Node node, String what) {
		if (unheld(node) != null) {
			throw new IllegalArgumentException(unheld(node).what());
		}
		this.type = type;
		this.what = what;
		this.root = lay(node, TOP);
	}

	private Laid lay(Node node, int level) {
		if (node instanceof Scalar s) {
			int first = lanes.size();
			for (Lane lane : s.kind().lanes) {
				levels.computeIfAbsent(level, l -> new ArrayList<>()).add(lanes.size());
				lanes.add(lane);
			}
			return new LaidScalar(s.kind(), first);
		}
		if (node instanceof Record r) {
			List<Laid> fields = new ArrayList<>();
			for (Node field : r.fields()) {
				fields.add(lay(field, level));
			}
			return new LaidRecord(r.typeName(), r.names(), fields);
		}
		if (node instanceof ObjectType o) {
			int present = lanes.size();
			levels.computeIfAbsent(level, l -> new ArrayList<>()).add(present);
			lanes.add(Lane.NUMBERS);
			List<Laid> fields = new ArrayList<>();
			for (Node field : o.fields()) {
				fields.add(lay(field, level));
			}
			return new LaidObject(o.type(), present, o.names(), fields);
		}
		if (node instanceof Collection c) {
			int count = lanes.size();
			levels.computeIfAbsent(level, l -> new ArrayList<>()).add(count);
			lanes.add(Lane.NUMBERS);
			int id = collections++;
			int keys = -1;
			if (c.key() != null) {
				keys = lanes.size();
				levels.computeIfAbsent(id, l -> new ArrayList<>()).add(keys);
				lanes.add(c.key() == Kind.TEXT ? Lane.TEXTS : Lane.NUMBERS);
			}
			LaidCollection laid = new LaidCollection(c.type(), id, count, c.key(), c.indexBy(), keys,
					lay(c.element(), id));
			laidCollections.add(laid);
			return laid;
		}
		throw new IllegalArgumentException(((Unheld) node).what());
	}

	/** Whether the variable is an {@code INDEX BY VARCHAR2}, whose keys are texts (#679). */
	public boolean keyedByText() {
		return root instanceof LaidCollection c && c.key() == Kind.TEXT;
	}

	/** Whether the variable is a RECORD, a value of one element, not a collection. */
	public boolean isRecord() {
		return root instanceof LaidRecord;
	}

	@Override
	public String variableType() {
		return type;
	}

	@Override
	public List<String> declarations(String variable) {
		List<String> declared = new ArrayList<>(List.of(variable + " " + type + ";"));
		for (LaidCollection c : laidCollections) {
			declared.add(variable + "p" + c.id() + " PLS_INTEGER := 0;");
			// an INDEX BY VARCHAR2's keys, read and sent as text (#679)
			declared.add(variable + "i" + c.id() + (c.key() == Kind.TEXT ? " VARCHAR2(32767);" : " PLS_INTEGER;"));
			if (c.key() != null) {
				declared.add(variable + "k" + c.id() + (c.key() == Kind.TEXT ? " VARCHAR2(4000);" : " NUMBER;"));
			}
		}
		for (int j = 0; j < lanes.size(); j++) {
			declared.add(variable + "_" + j + " " + lanes.get(j).type + ";");
		}
		return declared;
	}

	@Override
	public int binds() {
		return lanes.size();
	}

	@Override
	public String input(String variable) {
		StringBuilder sql = new StringBuilder();
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(j == 0 ? "" : " ").append(variable).append('_').append(j).append(" := ?;");
		}
		in(root, variable, variable, "1", sql);
		return sql.toString();
	}

	private void in(Laid node, String variable, String target, String index, StringBuilder sql) {
		if (node instanceof LaidScalar s) {
				String[] lists = new String[s.kind().lanes.length];
				for (int l = 0; l < lists.length; l++) {
					lists[l] = variable + "_" + (s.first() + l) + "(" + index + ")";
				}
				sql.append(' ').append(target).append(" := ").append(in(s.kind(), lists)).append(';');
		} else if (node instanceof LaidRecord r) {
				for (int f = 0; f < r.fields().size(); f++) {
					in(r.fields().get(f), variable, target + "." + r.names().get(f), index, sql);
				}
		} else if (node instanceof LaidObject o && o.fields().isEmpty()) {
				// an opaque type, as ANYDATA, which has no attributes to make it of: NULL, as Java sent it
				sql.append(' ').append(target).append(" := NULL;");
		} else if (node instanceof LaidObject o) {
				sql.append(" IF ").append(variable).append('_').append(o.present()).append('(').append(index)
						.append(") = 1 THEN ").append(target).append(" := ").append(o.type()).append('(')
						.append(String.join(", ", java.util.Collections.nCopies(o.fields().size(), "NULL")))
						.append(");");
				for (int f = 0; f < o.fields().size(); f++) {
					in(o.fields().get(f), variable, target + "." + o.names().get(f), index, sql);
				}
				// NULL, made so: an INDEX BY's element exists only once assigned (#679)
				sql.append(" ELSE ").append(target).append(" := NULL; END IF;");
		} else if (node instanceof LaidCollection c && c.key() != null) {
				// an INDEX BY at its keys, each one Oracle refuses, longer than its key or out of its range, said; and
				// keys the session's NLS_COMP and NLS_SORT make one, as IndexByText refuses them (#679)
				String count = variable + "_" + c.count() + "(" + index + ")";
				String x = variable + "x" + c.id();
				String p = variable + "p" + c.id();
				String k = variable + "k" + c.id();
				sql.append(" IF ").append(count).append(" >= 0 THEN ").append(target).append(".DELETE; FOR ")
						.append(x).append(" IN 1 .. ").append(count).append(" LOOP ").append(p).append(" := ").append(p)
						.append(" + 1; ").append(k).append(" := ").append(variable).append('_').append(c.keys())
						.append('(').append(p).append("); BEGIN");
				in(c.element(), variable, target + "(" + k + ")", p, sql);
				sql.append(" EXCEPTION WHEN VALUE_ERROR THEN ")
						.append(refusal(literal(what + " is INDEX BY " + c.indexBy()
								+ ", and the key '") + " || " + k + " || " + literal("' does not fit it: ") + " || SQLERRM"))
						.append(" END; END LOOP; IF ").append(target).append(".COUNT <> ").append(count).append(" THEN ")
						.append(refusal(literal(what + ": ") + " || " + count + " || " + literal(" keys sent, ") + " || "
								+ target + ".COUNT || "
								+ literal(" kept: the session's NLS_COMP and NLS_SORT make some of them one key, as a"
										+ " linguistic, case-insensitive comparison does to 'a' and 'A'; send keys that"
										+ " differ in that comparison, or compare in BINARY")))
						.append(" END IF; END IF;");
		} else if (node instanceof LaidCollection c) {
				String count = variable + "_" + c.count() + "(" + index + ")";
				String x = variable + "x" + c.id();
				String p = variable + "p" + c.id();
				sql.append(" IF ").append(count).append(" >= 0 THEN ").append(target).append(" := ").append(c.type())
						.append("(); ").append(target).append(".EXTEND(").append(count).append("); FOR ").append(x)
						.append(" IN 1 .. ").append(count).append(" LOOP ").append(p).append(" := ").append(p)
						.append(" + 1;");
				in(c.element(), variable, target + "(" + x + ")", p, sql);
				sql.append(" END LOOP; ELSE ").append(target).append(" := NULL; END IF;");
		}
	}

	/** The element's or field's value, from its lists, {@code lists}, at its index. */
	private static String in(Kind kind, String[] lists) {
		// from its own fields: Oracle 11.2 compiles no CAST of a DATE AS TIMESTAMP(9) in PL/SQL, PLS-00906
		String at = "TO_TIMESTAMP(TO_CHAR(" + lists[0] + ", 'SYYYY-MM-DD HH24:MI:SS'), 'SYYYY-MM-DD HH24:MI:SS')";
		String nanos = lists.length > 1 ? " + NUMTODSINTERVAL(" + lists[1] + " / 1000000000, 'SECOND')" : "";
		return switch (kind) {
			case NUMBER, TEXT, RAW, DATE -> lists[0];
			case FLAG -> "(" + lists[0] + " = 1)";
			case NATIONAL -> "UTL_I18N.RAW_TO_NCHAR(" + lists[0] + ", 'AL32UTF8')";
			case DOUBLE -> "UTL_RAW.CAST_TO_BINARY_DOUBLE(" + lists[0] + ")";
			case FLOAT -> "UTL_RAW.CAST_TO_BINARY_FLOAT(" + lists[0] + ")";
			case TIMESTAMP -> at + nanos;
			case LOCAL -> "FROM_TZ(" + at + nanos + ", DBTIMEZONE)";
			case ZONED -> "FROM_TZ(" + at + nanos + ", '+00:00') AT TIME ZONE " + lists[2];
			case DAY_TO_SECOND -> "TO_DSINTERVAL(" + lists[0] + ")";
			case YEAR_TO_MONTH -> "TO_YMINTERVAL(" + lists[0] + ")";
		};
	}

	@Override
	public String output(String variable) {
		StringBuilder sql = new StringBuilder();
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(j == 0 ? "" : " ").append(variable).append('_').append(j).append(" := ")
					.append(lanes.get(j).type).append("();");
		}
		for (int c = 0; c < collections; c++) {
			sql.append(' ').append(variable).append('p').append(c).append(" := 0;");
		}
		sql.append(" BEGIN");
		extend(variable, TOP, sql);
		out(root, variable, variable, "1", sql);
		sql.append(" EXCEPTION WHEN SUBSCRIPT_OUTSIDE_LIMIT THEN ")
				.append(refusal(literal(what + " holds more than " + MOST_ELEMENTS + " values of one kind at one"
						+ " level, counted across its elements, and Oracle 11.2's driver reads a type a package"
						+ " declares only through lists of at most " + MOST_ELEMENTS + " (#452)")))
				.append(" WHEN VALUE_ERROR THEN ")
				.append(refusal(literal(what + ": a value or a key it holds does not fit the list Oracle 11.2's driver"
						+ " reads it through (#452), a text above 4,000 bytes, or a RAW or a national text above 2,000: ")
						+ " || SQLERRM"))
				.append(" END;");
		for (int j = 0; j < lanes.size(); j++) {
			sql.append(" ? := ").append(variable).append('_').append(j).append(';');
		}
		return sql.toString();
	}

	/** Makes room, in each list indexed at {@code level}, for one more value. */
	private void extend(String variable, int level, StringBuilder sql) {
		for (int j : levels.getOrDefault(level, List.of())) {
			sql.append(' ').append(variable).append('_').append(j).append(".EXTEND;");
		}
	}

	private void out(Laid node, String variable, String source, String index, StringBuilder sql) {
		if (node instanceof LaidScalar s) {
				String[] outs = out(s.kind(), source);
				for (int l = 0; l < outs.length; l++) {
					sql.append(' ').append(variable).append('_').append(s.first() + l).append('(').append(index)
							.append(") := ").append(outs[l]).append(';');
				}
		} else if (node instanceof LaidRecord r) {
				for (int f = 0; f < r.fields().size(); f++) {
					out(r.fields().get(f), variable, source + "." + r.names().get(f), index, sql);
				}
		} else if (node instanceof LaidObject o && o.fields().isEmpty()) {
				sql.append(" IF ").append(source).append(" IS NOT NULL THEN ")
						.append(refusal(literal(what + ": " + o.type().replace("\"", "") + ", an opaque type it holds,"
								+ " is not NULL, and no list holds it (#679)")))
						.append(" END IF; ").append(variable).append('_').append(o.present()).append('(').append(index)
						.append(") := 0;");
		} else if (node instanceof LaidObject o) {
				sql.append(' ').append(variable).append('_').append(o.present()).append('(').append(index)
						.append(") := CASE WHEN ").append(source).append(" IS NULL THEN 0 ELSE 1 END; IF ")
						.append(source).append(" IS NOT NULL THEN");
				for (int f = 0; f < o.fields().size(); f++) {
					out(o.fields().get(f), variable, source + "." + o.names().get(f), index, sql);
				}
				sql.append(" END IF;");
		} else if (node instanceof LaidCollection c) {
				String i = variable + "i" + c.id();
				String p = variable + "p" + c.id();
				// an INDEX BY is never NULL, and takes no IS NULL
				String isNull = c.key() != null ? "1 = 0" : source + " IS NULL";
				sql.append(' ').append(variable).append('_').append(c.count()).append('(').append(index)
						.append(") := CASE WHEN ").append(isNull).append(" THEN -1 ELSE ").append(source)
						.append(".COUNT END; IF NOT (").append(isNull).append(") THEN ").append(i).append(" := ")
						.append(source).append(".FIRST; WHILE ").append(i).append(" IS NOT NULL LOOP ").append(p)
						.append(" := ").append(p).append(" + 1;");
				extend(variable, c.id(), sql);
				if (c.key() != null) {
					sql.append(' ').append(variable).append('_').append(c.keys()).append('(').append(p).append(") := ")
							.append(i).append(';');
				}
				out(c.element(), variable, source + "(" + i + ")", p, sql);
				sql.append(' ').append(i).append(" := ").append(source).append(".NEXT(").append(i)
						.append("); END LOOP; END IF;");
		}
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

	/**
	 * Binds {@code value}, the argument as its binding made it, a {@code LocalArray} or a {@code Struct}, as its
	 * lists, from {@code position}.
	 */
	@Override
	public void bind(CallableStatement statement, int position, Object value) throws SQLException {
		Connection connection = statement.getConnection();
		List<List<Object>> held = new ArrayList<>();
		for (int j = 0; j < lanes.size(); j++) {
			held.add(new ArrayList<>());
		}
		put(root, value, held, connection, 1);
		for (int j = 0; j < lanes.size(); j++) {
			if (held.get(j).size() > MOST_ELEMENTS) {
				throw new PlsqlMappingException(what + " holds " + held.get(j).size() + " values of one kind at one"
						+ " level, counted across its elements, and Oracle 11.2's driver sends a type a package"
						+ " declares only through lists of at most " + MOST_ELEMENTS + " (#452)");
			}
		}
		for (int j = 0; j < lanes.size(); j++) {
			statement.setArray(position + j, list(connection, lanes.get(j), held.get(j).toArray()));
		}
	}

	/** Puts {@code value}, of {@code node}, in its lists; {@code index} the top element it is in, from 1. */
	private void put(Laid node, Object value, List<List<Object>> held, Connection connection, int index)
			throws SQLException {
		if (node instanceof LaidScalar s) {
				Object[] crossed = toLists(s.kind(), value, connection, index);
				for (int l = 0; l < crossed.length; l++) {
					held.get(s.first() + l).add(crossed[l]);
				}
		} else if (node instanceof LaidRecord r) {
				Object[] attributes = value == null ? null : ((Struct) value).getAttributes();
				for (int f = 0; f < r.fields().size(); f++) {
					put(r.fields().get(f), attributes == null ? null : attributes[f], held, connection, index);
				}
		} else if (node instanceof LaidObject o) {
				if (value != null && o.fields().isEmpty()) {
					throw new PlsqlMappingException(what + ": " + o.type().replace("\"", "") + ", an opaque type it"
							+ " holds, has a value, and no list Oracle 11.2's driver binds holds it: send it NULL (#679)");
				}
				held.get(o.present()).add(value == null ? BigDecimal.ZERO : BigDecimal.ONE);
				Object[] attributes = value == null ? null : attributesOf((Struct) value);
				for (int f = 0; f < o.fields().size(); f++) {
					put(o.fields().get(f), attributes == null ? null : attributes[f], held, connection, index);
				}
		} else if (node instanceof LaidCollection c) {
				Object[] elements = value == null ? null : elementsOf(value);
				held.get(c.count()).add(elements == null ? BigDecimal.ONE.negate() : BigDecimal.valueOf(elements.length));
				Object[] keys = c.key() == null || elements == null ? null
						: value instanceof io.github.rponte.penitent.internal.binding.LocalArray local ? local.keys()
						: null;
				if (elements != null) {
					for (int e = 0; e < elements.length; e++) {
						int at = c == root ? e + 1 : index;
						if (c.key() != null) {
							held.get(c.keys()).add(keyOf(c.key(), keys == null ? e + 1 : keys[e], connection, at));
						}
						put(c.element(), elements[e], held, connection, at);
					}
				}
		}
	}

	/**
	 * A collection's elements: a {@code LocalArray}'s, as their writers gave them; a driver's, of a type of the schema,
	 * as its own types, which keep a date's time and a year before Christ.
	 */
	private static Object[] elementsOf(Object value) throws SQLException {
		Object real = DriverBoundary.real(value);
		if (real instanceof oracle.sql.ARRAY oracle) {
			return DriverBoundary.guarded("ARRAY.getOracleArray", null, oracle::getOracleArray);
		}
		return (Object[]) ((Array) value).getArray();
	}

	/** An OBJECT's attributes, a driver's as its own types, which keep a date's time and a year before Christ. */
	private static Object[] attributesOf(Struct struct) throws SQLException {
		Object real = DriverBoundary.real(struct);
		if (real instanceof oracle.sql.STRUCT oracle) {
			return DriverBoundary.guarded("STRUCT.getOracleAttributes", null, oracle::getOracleAttributes);
		}
		return struct.getAttributes();
	}

	private Array list(Connection connection, Lane lane, Object[] values) throws SQLException {
		try {
			return connection.unwrap(oracle.jdbc.OracleConnection.class).createOracleArray(lane.type, values);
		} catch (SQLException e) {
			if (e.getErrorCode() == 17072) {
				throw new PlsqlMappingException(what + ": a value does not fit the list Oracle 11.2's driver sends"
						+ " it through (#452), a text above 4,000 bytes: " + e.getMessage(), e);
			}
			throw e;
		}
	}

	/** {@code value}, an element or a field as its writer gave it, as its lists take it. */
	private Object[] toLists(Kind kind, Object value, Connection connection, int index) throws SQLException {
		if (value == null) {
			return new Object[kind.lanes.length];
		}
		// a schema collection's element, inside the argument, comes as the driver's own type
		if (value instanceof oracle.sql.NUMBER number) {
			value = number.bigDecimalValue();
		} else if (value instanceof oracle.sql.CHAR text) {
			value = text.stringValue();
		} else if (value instanceof oracle.sql.RAW raw) {
			value = raw.getBytes();
		} else if (value instanceof oracle.sql.ROWID rowid) {
			value = rowid.stringValue();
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

	/**
	 * An {@code INDEX BY}'s key as its list takes it: a number, or a text of at most 4,000 bytes in the database's
	 * character set, an {@code ODCIVARCHAR2LIST}'s element (#679).
	 */
	private Object keyOf(Kind key, Object value, Connection connection, int index) {
		if (key == Kind.NUMBER) {
			return BigDecimal.valueOf(((Number) value).longValue());
		}
		String text = (String) value;
		if (text.length() > 1000) {
			long bytes = io.github.rponte.penitent.internal.convert.DatabaseCharset.bytesIn(text,
					io.github.rponte.penitent.internal.convert.DatabaseCharset.of(connection));
			if (bytes > 4000) {
				throw new PlsqlMappingException(what + ": a key of " + bytes + " bytes, '" + text.substring(0, 20)
						+ "...', in its element " + index + ", and Oracle 11.2's driver sends an INDEX BY VARCHAR2 only"
						+ " through a list of VARCHAR2(4000), keys of at most 4,000 bytes (#679)");
			}
		}
		return text;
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

	/** A {@code NULL} collection, or a RECORD of {@code NULL} fields, which is what PL/SQL has for a NULL one. */
	@Override
	public void bindNull(CallableStatement statement, int position) throws SQLException {
		bind(statement, position, null);
	}

	@Override
	public void registerOut(CallableStatement statement, int position) throws SQLException {
		for (int j = 0; j < lanes.size(); j++) {
			statement.registerOutParameter(position + j, Types.ARRAY, lanes.get(j).type);
		}
	}

	/**
	 * The argument handed back from {@code position}, as the driver gives a value of its type: a collection's
	 * elements, {@code null} for a {@code NULL} one; or a RECORD, a {@code LocalStruct}. A nested collection is a
	 * {@code LocalArray}, a nested RECORD a {@code LocalStruct}.
	 */
	public Object read(CallableStatement statement, int position) throws SQLException {
		Object taken = taken(statement, position);
		return taken instanceof io.github.rponte.penitent.internal.binding.LocalArray array ? array.getArray() : taken;
	}

	/**
	 * The argument handed back from {@code position}, as {@link #read}, a collection as a {@code LocalArray}, which an
	 * {@code INDEX BY}'s keys come in (#679); {@code null} for a {@code NULL} collection.
	 */
	public Object taken(CallableStatement statement, int position) throws SQLException {
		Object[][] held = new Object[lanes.size()][];
		for (int j = 0; j < lanes.size(); j++) {
			Array array = (Array) statement.getObject(position + j);
			Object real = DriverBoundary.real(array);
			held[j] = lanes.get(j) == Lane.DATES && real instanceof oracle.sql.ARRAY oracle
					? DriverBoundary.guarded("ARRAY.getOracleArray", null, oracle::getOracleArray)
					: (Object[]) array.getArray();
		}
		return take(root, held, new int[lanes.size()]);
	}

	private static Object take(Laid node, Object[][] held, int[] next) {
		if (node instanceof LaidScalar s) {
			Object[] crossed = new Object[s.kind().lanes.length];
			for (int l = 0; l < crossed.length; l++) {
				crossed[l] = held[s.first() + l][next[s.first() + l]++];
			}
			return fromLists(s.kind(), crossed);
		}
		if (node instanceof LaidRecord r) {
			Object[] attributes = new Object[r.fields().size()];
			for (int f = 0; f < attributes.length; f++) {
				attributes[f] = take(r.fields().get(f), held, next);
			}
			return new io.github.rponte.penitent.internal.binding.LocalStruct(r.typeName(), attributes);
		}
		if (node instanceof LaidObject o) {
			Object present = held[o.present()][next[o.present()]++];
			// a NULL one's attributes are each NULL in their lists, taken all the same
			Object[] attributes = new Object[o.fields().size()];
			for (int f = 0; f < attributes.length; f++) {
				attributes[f] = take(o.fields().get(f), held, next);
			}
			return present != null && ((Number) present).intValue() == 1
					? new io.github.rponte.penitent.internal.binding.LocalStruct(o.type(), attributes)
					: null;
		}
		LaidCollection c = (LaidCollection) node;
		Object counted = held[c.count()][next[c.count()]++];
		int count = counted == null ? -1 : ((Number) counted).intValue();
		if (count < 0) {
			return null;
		}
		Object[] elements = new Object[count];
		Object[] keys = c.key() == null ? null : new Object[count];
		for (int e = 0; e < count; e++) {
			if (keys != null) {
				Object key = held[c.keys()][next[c.keys()]++];
				keys[e] = c.key() == Kind.TEXT ? key : (Object) ((Number) key).intValue();
			}
			elements[e] = take(c.element(), held, next);
		}
		return new io.github.rponte.penitent.internal.binding.LocalArray(c.type(), elements, keys);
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
