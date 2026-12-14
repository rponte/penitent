package io.github.rponte.penitent.internal.metadata;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Which fields of a package RECORD are {@code NOT NULL} (#436), asked of PL/SQL itself, as no view of the dictionary
 * tells it: {@code ALL_PLSQL_TYPE_ATTRS} has no such column, nor does the table behind it, on any version measured.
 *
 * <p>A block assigns {@code NULL} to each field, one per line, and the compiler answers {@code PLS-00382}, "expression
 * is of wrong type", on the line of each field that is {@code NOT NULL}: written so, of a {@code NOT NULL} subtype, as
 * {@code NATURALN} or {@code SIMPLE_INTEGER}, or anchored to a {@code NOT NULL} item. The compiler sees what was
 * compiled, a wrapped spec and conditional compilation included, which reading the source could not. The block sits
 * inside {@code IF 1 = 0}: the compiler checks the dead branch all the same, and a block that compiles runs nothing,
 * neither the fields' initializers nor the package's initialization, measured on 12.2, 23ai and 26ai.
 *
 * <p>The database returns at most about 20 error entries of a block, each field two: so at most 10 fields go in a
 * block, and, should a block's errors come back as many as may have been cut, as by a language whose messages are
 * longer, the next block starts after the last field reported. A block costs about 1 ms, and no logical read, and a type is asked once for the
 * proxy's life (see {@link TypeDescriptions#notNullFields}).
 *
 * <p>An {@code INDEX BY} field answers {@code PLS-00382} too, without a constraint, since an associative array cannot
 * be {@code NULL}: the caller leaves it out. A nested RECORD field does not answer, even when one of its own fields is
 * {@code NOT NULL}: it is asked about as a type of its own.
 */
public final class NotNullFields {

	/** At most as many fields per block as the database reports errors of: two entries each, about 20 in all. */
	static final int PER_BLOCK = 10;

	/** The line of the first field in a block: see {@link #block}. */
	private static final int FIRST_LINE = 5;

	/** {@code ORA-06550: line N, column M:} then {@code PLS-00382}, in any language: the line is its first number. */
	private static final Pattern WRONG_TYPE = Pattern.compile("ORA-06550:[^0-9\\n]*(\\d+)[^0-9\\n]+\\d+:\\s*PLS-00382");

	/** Any {@code PLS-} error, to tell one that is not {@code PLS-00382} from it. */
	private static final Pattern PLS = Pattern.compile("PLS-(\\d{5})");

	private NotNullFields() {
	}

	/** How many blocks were compiled, in this JVM: for a test to tell when the library asks. */
	private static final java.util.concurrent.atomic.AtomicLong BLOCKS = new java.util.concurrent.atomic.AtomicLong();

	/** How many blocks were compiled to ask which fields are {@code NOT NULL}, in this JVM. */
	public static long blocksCompiled() {
		return BLOCKS.get();
	}

	/** The fields of {@code type}, among {@code fields}, that are {@code NOT NULL}, in their order. */
	static Set<String> detect(CompositeType type, List<String> fields, Connection connection) {
		long start = System.nanoTime();
		Set<String> notNull = new LinkedHashSet<>();
		List<String> blocks = new java.util.ArrayList<>();
		int from = 0;
		while (from < fields.size()) {
			List<String> chunk = fields.subList(from, Math.min(from + PER_BLOCK, fields.size()));
			blocks.add(block(type, chunk));
			Reported reported = reported(type, chunk, connection);
			reported.indexes().forEach(index -> notNull.add(chunk.get(index)));
			// the errors come in the order of the lines: a list the database may have cut, of as many entries as it
			// keeps, is followed from the field after the last one it reported, so that none is left unasked
			int last = reported.indexes().isEmpty() ? -1 : reported.indexes().get(reported.indexes().size() - 1);
			from += reported.entries() >= MAY_BE_CUT && last < chunk.size() - 1 ? last + 1 : chunk.size();
		}
		io.github.rponte.penitent.internal.log.CallLog.notNullFields(type.qualifiedBindName().replace("\"", ""), start,
				notNull, blocks);
		return java.util.Collections.unmodifiableSet(notNull);
	}

	/**
	 * From how many {@code ORA-06550} entries a block's errors may have been cut: the database kept 20 of short
	 * messages, and 17 of long ones, about 2 KB, measured on 12.2 and 26ai. Each field reported is two entries.
	 */
	static final int MAY_BE_CUT = 16;

	private static final Pattern ENTRY = Pattern.compile("ORA-06550");

	/**
	 * What a block reported: the indexes in its chunk of the fields the compiler reported as {@code NOT NULL}, in
	 * order, and how many error entries came back.
	 */
	private record Reported(List<Integer> indexes, int entries) {
	}

	private static Reported reported(CompositeType type, List<String> chunk, Connection connection) {
		BLOCKS.incrementAndGet();
		try (Statement statement = connection.createStatement()) {
			statement.execute(block(type, chunk));
			return new Reported(List.of(), 0);
		} catch (SQLException e) {
			String message = String.valueOf(e.getMessage());
			if (e.getErrorCode() != 6550 || unexpected(message)) {
				throw new PlsqlMappingException("could not tell which fields of " + type.bindName() + " are NOT NULL,"
						+ " which Penitent asks PL/SQL before it sends a NULL in one: " + message, e);
			}
			java.util.SortedSet<Integer> lines = new java.util.TreeSet<>();
			Matcher matcher = WRONG_TYPE.matcher(message);
			while (matcher.find()) {
				int index = Integer.parseInt(matcher.group(1)) - FIRST_LINE;
				if (index >= 0 && index < chunk.size()) {
					lines.add(index);
				}
			}
			return new Reported(List.copyOf(lines), (int) ENTRY.matcher(message).results().count());
		}
	}

	/** Whether the compiler reported an error that is not {@code PLS-00382}, which the block does not expect. */
	private static boolean unexpected(String message) {
		Matcher matcher = PLS.matcher(message);
		while (matcher.find()) {
			if (!"00382".equals(matcher.group(1))) {
				return true;
			}
		}
		return false;
	}

	/** The block that asks about {@code chunk}: every name in quotes, as the dictionary spells it. */
	static String block(CompositeType type, List<String> chunk) {
		StringBuilder block = new StringBuilder("begin\n  if 1 = 0 then\n    declare r ")
				.append(quoted(type.schema())).append('.').append(quoted(type.container())).append('.')
				.append(quoted(type.simpleName())).append(";\n    begin\n");
		for (String field : chunk) {
			block.append("      r.").append(quoted(field)).append(" := null;\n");
		}
		return block.append("    end;\n  end if;\nend;").toString();
	}

	private static String quoted(String name) {
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}
}
