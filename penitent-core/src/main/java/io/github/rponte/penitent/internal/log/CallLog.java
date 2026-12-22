package io.github.rponte.penitent.internal.log;

import java.lang.reflect.Method;
import java.sql.Array;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.internal.metadata.CallStatement;
import io.github.rponte.penitent.internal.metadata.Dictionary;

/**
 * The log of a call. There are two loggers, so that turning on the SQL does not expose the data:
 *
 * <ul>
 * <li>{@value #CALL}, at debug: the routine or block, the SQL as sent to the driver, the elapsed
 * time, the failure and the dictionary lookup;
 * <li>{@value #BIND}, at trace: the values sent, the return value and the {@code OUT} values.
 * </ul>
 *
 * <p>Values are shown as they were sent to the driver, not through Java's {@code toString}: an
 * OBJECT shows up as {@code ADDRESS_T('Street A', 1)}. Long text and large collections are truncated.
 *
 * <p>From {@value #ONE_PER_LINE} parameters on, the values are shown one per line, with the names
 * aligned, and so is the SQL of a call by name. By position, the SQL stays on one line: one
 * {@code ?} per line would show nothing.
 *
 * <p>A collection with more than one element is shown one element per line, and each line is a
 * separate log record, with the logger's prefix: {@code grep} still finds the logger and the level.
 * A line break inside a value is shown as {@code \n}, so that no value can create a line that looks
 * like a record from the library.
 */
public final class CallLog implements CallListener {

	static final String CALL = "io.github.rponte.penitent.call";
	static final String BIND = "io.github.rponte.penitent.bind";

	private static final Logger CALLS = LoggerFactory.getLogger(CALL);
	private static final Logger BINDS = LoggerFactory.getLogger(BIND);

	/** As in jOOQ: enough to recognize the value, without flooding the log. */
	static final int MAX_TEXT = 2000;
	static final int MAX_ELEMENTS = 5;

	/** The width of the labels, such as {@code "-> with bind values"}; a continuation line aligns with the value. */
	private static final int LABEL = 19;
	private static final String CONTINUATION = " ".repeat(LABEL + 3);

	/** From how many parameters on each one gets its own line. */
	static final int ONE_PER_LINE = CallStatement.ONE_PER_LINE;

	private final long start = System.nanoTime();
	private final List<String[]> sent;
	private final List<String[]> outs;

	private CallLog() {
		boolean trace = BINDS.isTraceEnabled();
		this.sent = trace ? new ArrayList<>() : null;
		this.outs = trace ? new ArrayList<>() : null;
	}

	/** The routine, and its SQL as {@link CallStatement#prettySql()} lays it out: the SQL that was sent. */
	public static CallLog routine(String qualifiedName, Method method, CallStatement statement) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Calling routine     : {} <- {}", qualifiedName, javaName(method));
			lines(CALLS, false, "-> SQL", statement.prettySql());
		}
		return new CallLog();
	}

	private static String pad(String name, int width) {
		return name + " ".repeat(width - name.length());
	}

	public static CallLog block(Method method, String sql) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Calling block       : {}", javaName(method));
			lines(CALLS, false, "-> SQL", sql.strip());
		}
		return new CallLog();
	}

	public static void described(String qualifiedName, long startNanos) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Read dictionary     : {} in {} ms", qualifiedName, elapsedMillis(startNanos));
		}
	}

	/**
	 * Whether the driver describes {@code type}, a package RECORD with a field of an integer type of PL/SQL (#478),
	 * asked since {@code startNanos}: {@code yes}, {@code no, ORA-17060}, or {@code not known} with the failure that
	 * says neither. The driver asks the database for the type's shape, unless it already knows it; no value is sent.
	 */
	public static void driverDescribes(String type, String answer, long startNanos) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Driver describes    : {}: {} ({} ms)", type, answer, elapsedMillis(startNanos));
		}
	}

	/**
	 * Which fields of each package RECORD of {@code fields}, by its name, are {@code NOT NULL} (#436), asked of PL/SQL
	 * since {@code startNanos}, in a round trip for each of {@code rounds}, its blocks (#479): at debug, a line per
	 * type, with the fields, and one with the cost, or the cost on the type's line when one type was asked; at trace,
	 * {@code roundSql}, the block that compiled them, once, and each round's blocks, numbered within the round, a round
	 * after the first under a label of its own. A block is SQL alone, holds no value and never runs.
	 */
	public static void notNullFields(Map<String, ? extends java.util.Collection<String>> fields,
			List<List<String>> rounds, String roundSql, long startNanos) {
		if (CALLS.isDebugEnabled()) {
			int blocks = rounds.stream().mapToInt(List::size).sum();
			String cost = blocks + (blocks == 1 ? " block, " : " blocks, ") + rounds.size()
					+ (rounds.size() == 1 ? " round trip, " : " round trips, ") + elapsedMillis(startNanos) + " ms";
			List<String> lines = new ArrayList<>();
			fields.forEach((type, names) -> lines.add("fields of " + type + ": "
					+ (names.isEmpty() ? "none" : String.join(", ", names))));
			if (lines.size() == 1) {
				lines.set(0, lines.get(0) + " (" + cost + ")");
			} else {
				lines.add(fields.size() + " types, " + cost);
			}
			lines(CALLS, false, "Read NOT NULL", String.join("\n", lines));
		}
		if (CALLS.isTraceEnabled()) {
			lines(CALLS, true, "-> SQL", roundSql);
			for (int r = 0; r < rounds.size(); r++) {
				List<String> blocks = rounds.get(r);
				if (r > 0) {
					lines(CALLS, true, "-> round " + (r + 1), "the same SQL, from the field after the last one reported");
				}
				for (int i = 0; i < blocks.size(); i++) {
					lines(CALLS, true, "-> block " + (i + 1) + " of " + blocks.size(), blocks.get(i));
				}
			}
		}
	}

	/** A type given to the driver by another name: see {@code TypeNameIntegration}. */
	public static void typeRenamed(String name, String renamed) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("-> type name        : {} as {}", name, renamed);
		}
	}

	/**
	 * At warn, unlike the rest of this log: a value the driver will read wrong, in silence. The call
	 * itself goes on, since true and false still read right. See {@code NullBooleanOutputs}.
	 *
	 * @param what the routine or block and how the BOOLEAN comes back, as in
	 *        {@code "PKG.F returns a BOOLEAN"}
	 */
	public static void nullBooleanOutputMisread(String what, String driverVersion, int databaseVersion) {
		CALLS.warn("{}, and with Oracle driver {} against Oracle Database {}, a null BOOLEAN that comes back reads as"
				+ " true or false: driver 23 misreads it from a database before 23ai. Use the driver of the database's"
				+ " version, such as 21 or 19, or have the PL/SQL hand the value back as VARCHAR2 or NUMBER, as in"
				+ " CASE WHEN flag THEN 'Y' WHEN NOT flag THEN 'N' END, and declare Boolean. See the compatibility page"
				+ " of the documentation", what, driverVersion, databaseVersion);
	}

	/** The classes and types {@link #ignoredAttributesAbsent} warned of: once each, whatever the proxy. */
	private static final java.util.Set<String> IGNORED_ABSENT_WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * At warn, once per class and type: {@code @PlsqlIgnoreAttributes} names attributes the type does not have.
	 * Harmless, since there is nothing to skip, and expected of a release that is ready for an attribute before the
	 * schema adds it; or a name left behind after the attribute was dropped, which can go.
	 */
	public static void ignoredAttributesAbsent(Class<?> javaType, String typeName, List<String> names) {
		if (!IGNORED_ABSENT_WARNED.add(javaType.getName() + " " + typeName)) {
			return;
		}
		CALLS.warn("{} ignores {}, which {} does not have, with @PlsqlIgnoreAttributes: there is nothing to skip, and"
				+ " the class is read and written as the type is. As expected of a release ready for an attribute"
				+ " before the schema adds it; otherwise, the name is left from an attribute dropped, and can go",
				javaType.getSimpleName(), String.join(", ", names), typeName);
	}

	@Override
	public void bound(String name, Object value) {
		if (sent != null) {
			sent.add(new String[] { name, format(value) });
		}
	}

	@Override
	public void resultRead(Object value) {
		if (BINDS.isTraceEnabled()) {
			lines(BINDS, true, "<- result", format(value));
		}
	}

	@Override
	public void outRead(String name, Object value) {
		if (outs != null) {
			outs.add(new String[] { name, format(value) });
		}
	}

	/** Logged as the call log is created, by {@link #routine} or {@link #block}, with what each has at hand. */
	@Override
	public void beforeRun() {
		// the plan reaches the listener from decision 0003's step 4; until then the factory logs what it has
	}

	/** Nothing to log: the elapsed time is logged as the run ends. */
	@Override
	public void afterRoundTrip() {
	}

	/** All the {@code OUT} values in a single entry, like the values sent. */
	@Override
	public void afterOuts() {
		if (outs != null && !outs.isEmpty()) {
			lines(BINDS, true, "<- OUT values", values(outs));
		}
	}

	/** Before the round trip, because that is when everything that was sent is known. */
	@Override
	public void beforeRoundTrip() {
		if (sent != null) {
			lines(BINDS, true, "-> with bind values", sent.isEmpty() ? "(none)" : values(sent));
		}
	}

	/** {@code A=1, B=2} on one line or, from {@value #ONE_PER_LINE} on, one per line and aligned. */
	private static String values(List<String[]> values) {
		if (values.size() < ONE_PER_LINE) {
			List<String> inline = new ArrayList<>();
			for (String[] value : values) {
				inline.add(value[0] + "=" + value[1]);
			}
			return String.join(", ", inline);
		}
		int width = values.stream().mapToInt(value -> value[0].length()).max().orElse(0);
		List<String> lines = new ArrayList<>();
		for (String[] value : values) {
			// the lines inside a value, such as the elements of a collection, get the same indentation
			lines.add("  " + pad(value[0], width) + " = " + value[1].replace("\n", "\n  "));
		}
		return values.size() + " parameters\n" + String.join(",\n", lines);
	}

	/** One log record per line, and only the first one with the label. */
	private static void lines(Logger logger, boolean trace, String label, String text) {
		String[] lines = text.split("\n", -1);
		String first = String.format(Locale.ROOT, "%-" + LABEL + "s : %s", label, lines[0]);
		log(logger, trace, first);
		for (int i = 1; i < lines.length; i++) {
			log(logger, trace, CONTINUATION + lines[i]);
		}
	}

	private static void log(Logger logger, boolean trace, String line) {
		if (trace) {
			logger.trace(line);
		} else {
			logger.debug(line);
		}
	}

	@Override
	public void afterRun() {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("<- completed        : {} ms", elapsedMillis(start));
		}
	}

	/** One line, without a stack trace: the exception already reaches the caller. */
	@Override
	public void afterRunFailure(RuntimeException e) {
		if (CALLS.isDebugEnabled()) {
			Throwable cause = e instanceof Dictionary.SqlFailure && e.getCause() != null ? e.getCause() : e;
			CALLS.debug("<- failed           : {} ms: {}: {}", elapsedMillis(start), cause.getClass().getSimpleName(),
					oneLine(cause.getMessage()));
		}
	}

	private static long elapsedMillis(long startNanos) {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
	}

	/** The interface and the method, as in {@code Orders.place}. */
	public static String javaName(Method method) {
		return method.getDeclaringClass().getSimpleName() + "." + method.getName();
	}

	private static String oneLine(String message) {
		return message == null ? "" : message.strip().replaceAll("\\s*\\R\\s*", " | ");
	}

	static String format(Object value) {
		try {
			return formatValue(value);
		} catch (SQLException | RuntimeException e) {
			// logging never brings the call down
			return "(could not format " + value.getClass().getSimpleName() + ")";
		}
	}

	private static String formatValue(Object value) throws SQLException {
		if (value == null) {
			return "NULL";
		}
		if (value instanceof PlsqlOut<?> out) {
			return format(out.get());
		}
		if (value instanceof CharSequence text) {
			return "'" + escape(abbreviate(text.toString())).replace("'", "''") + "'";
		}
		if (value instanceof Struct struct) {
			List<String> attributes = new ArrayList<>();
			for (Object attribute : struct.getAttributes()) {
				attributes.add(format(attribute));
			}
			return struct.getSQLTypeName() + "(" + String.join(", ", attributes) + ")";
		}
		if (value instanceof Array array) {
			return elements(java.util.Arrays.asList((Object[]) array.getArray()));
		}
		if (value instanceof Clob clob) {
			return "CLOB(" + clob.length() + " chars)";
		}
		if (value instanceof Blob blob) {
			return "BLOB(" + blob.length() + " bytes)";
		}
		if (value instanceof byte[] bytes) {
			return "byte[" + bytes.length + "]";
		}
		if (value instanceof ResultSet) {
			return "cursor";
		}
		if (value instanceof Collection<?> collection) {
			return elements(collection);
		}
		if (value instanceof Object[] elements) {
			return elements(java.util.Arrays.asList(elements));
		}
		if (value.getClass().isArray()) {
			List<Object> elements = new ArrayList<>();
			for (int i = 0; i < java.lang.reflect.Array.getLength(value); i++) {
				elements.add(java.lang.reflect.Array.get(value, i));
			}
			return elements(elements);
		}
		return escape(abbreviate(String.valueOf(value)));
	}

	/** With more than one element, one per line; the lines inside an element get one more level of indentation. */
	private static String elements(Collection<?> elements) {
		List<String> shown = new ArrayList<>();
		for (Object element : elements) {
			if (shown.size() == MAX_ELEMENTS) {
				break;
			}
			shown.add(format(element));
		}
		if (elements.size() <= 1) {
			return "[" + String.join(", ", shown) + "]";
		}
		if (elements.size() > MAX_ELEMENTS) {
			shown.add("... (" + elements.size() + " elements)");
		}
		return "[\n  " + String.join(",\n", shown).replace("\n", "\n  ") + "\n]";
	}

	/** Structural line breaks are only the library's own: a line break in a value becomes text. */
	private static String escape(String text) {
		return text.replace("\r", "\\r").replace("\n", "\\n");
	}

	private static String abbreviate(String text) {
		return text.length() <= MAX_TEXT
				? text
				: text.substring(0, MAX_TEXT) + "... (" + text.length() + " chars)";
	}
}
