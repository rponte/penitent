package io.github.rponte.penitent.internal.metadata;

import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.log.CallLog;

/**
 * Which fields of a package RECORD are {@code NOT NULL} (#436), asked of PL/SQL itself, as no view of the dictionary
 * tells it: {@code ALL_PLSQL_TYPE_ATTRS} has no such column, nor does the table behind it, on any version measured.
 *
 * <p>A block assigns {@code NULL} to each field, one per line, and the compiler answers {@code PLS-00382}, "expression
 * is of wrong type", on the line of each field that is {@code NOT NULL}: written so, of a {@code NOT NULL} subtype, as
 * {@code SIMPLE_INTEGER}, or anchored to a {@code NOT NULL} item. The compiler sees what was compiled, a wrapped spec
 * and conditional compilation included, which reading the source could not. The block sits inside {@code IF 1 = 0}:
 * the compiler checks the dead branch all the same, and a block that compiles runs nothing, neither the fields'
 * initializers nor the package's initialization, measured on 12.2, 23ai and 26ai.
 *
 * <p><b>Every pending type in one round trip</b> (#479): one block runs each type's blocks through
 * {@code EXECUTE IMMEDIATE}, and hands back each one's errors, from {@code DBMS_UTILITY.FORMAT_ERROR_STACK}. Measured on
 * 12.2 and 26ai, the compiler reports the same lines there, cut at the same 20 entries, which the stack's 2,000 bytes
 * do not cut before, and still runs nothing. A block of its own took two round trips; 500 of them took 7.1 s with
 * 5 ms of latency, and 86 ms in one. The compilations themselves cost about 0.1 ms a block.
 *
 * <p>The database returns at most about 20 error entries of a block, each field two: so at most 10 fields go in a
 * block, and, should a block's errors come back as many as may have been cut, as by a language whose messages are
 * longer, another round asks from the field after the last one reported. A block stays within the 4,000 bytes of an
 * element of {@code SYS.ODCIVARCHAR2LIST}, with fewer fields if their names are long. A type is asked once for the
 * proxy's life (see {@link TypeDescriptions#askNotNull}).
 *
 * <p>An {@code INDEX BY} field answers {@code PLS-00382} too, without a constraint, since an associative array cannot
 * be {@code NULL}: the caller leaves it out. A nested RECORD field does not answer, even when one of its own fields is
 * {@code NOT NULL}: it is asked about as a type of its own.
 */
public final class NotNullFields {

	/** At most as many fields per block as the database reports errors of: two entries each, about 20 in all. */
	static final int PER_BLOCK = 10;

	/** At most as many bytes per block, below the 4,000 of an element of {@code SYS.ODCIVARCHAR2LIST}. */
	static final int BLOCK_BYTES = 3_900;

	/**
	 * From how many {@code ORA-06550} entries a block's errors may have been cut: the database kept 20 of short
	 * messages, and 17 of long ones, about 2 KB, measured on 12.2 and 26ai. Each field reported is two entries.
	 */
	static final int MAY_BE_CUT = 16;

	/** The line of the first field in a block: see {@link #block}. */
	private static final int FIRST_LINE = 5;

	/** {@code ORA-06550: line N, column M:} then {@code PLS-00382}, in any language: the line is its first number. */
	private static final Pattern WRONG_TYPE = Pattern.compile("ORA-06550:[^0-9\\n]*(\\d+)[^0-9\\n]+\\d+:\\s*PLS-00382");

	/** Any {@code PLS-} error, to tell one that is not {@code PLS-00382} from it. */
	private static final Pattern PLS = Pattern.compile("PLS-(\\d{5})");

	private static final Pattern ENTRY = Pattern.compile("ORA-06550");

	/** The block that compiles each of a round's blocks, and hands back the errors of each, or {@code NULL}. */
	static final String ROUND = """
			declare
			  blocks sys.odcivarchar2list := ?;
			  errors sys.odcivarchar2list := sys.odcivarchar2list();
			begin
			  for i in 1 .. blocks.count loop
			    errors.extend;
			    begin
			      execute immediate blocks(i);
			    exception
			      when others then
			        errors(i) := sys.dbms_utility.format_error_stack;
			    end;
			  end loop;
			  ? := errors;
			end;""";

	private NotNullFields() {
	}

	/** How many blocks were compiled, in this JVM: for a test to tell when the library asks. */
	private static final java.util.concurrent.atomic.AtomicLong BLOCKS = new java.util.concurrent.atomic.AtomicLong();

	/** How many round trips asked, in this JVM: for a test to tell how the library asks. */
	private static final java.util.concurrent.atomic.AtomicLong ROUNDS = new java.util.concurrent.atomic.AtomicLong();

	/** How many blocks were compiled to ask which fields are {@code NOT NULL}, in this JVM. */
	public static long blocksCompiled() {
		return BLOCKS.get();
	}

	/** How many round trips asked which fields are {@code NOT NULL}, in this JVM. */
	public static long roundTrips() {
		return ROUNDS.get();
	}

	/** A block of a round: the type, the fields from {@code from} it asks about, and its text. */
	private record Block(CompositeType type, int from, List<String> fields, String text) {
	}

	/**
	 * The {@code NOT NULL} fields of each type of {@code pending}, a type with the fields to ask about, in one round
	 * trip, and one more for each list the database may have cut.
	 */
	static Map<CompositeType, Set<String>> detect(Map<CompositeType, List<String>> pending, Connection connection) {
		long start = System.nanoTime();
		Map<CompositeType, Set<String>> found = new LinkedHashMap<>();
		pending.keySet().forEach(type -> found.put(type, new LinkedHashSet<>()));
		List<Block> round = new ArrayList<>();
		pending.forEach((type, fields) -> round.addAll(blocks(type, fields, 0)));
		List<List<String>> asked = new ArrayList<>();
		while (!round.isEmpty()) {
			asked.add(round.stream().map(Block::text).toList());
			String[] errors = run(round, connection);
			List<Block> next = new ArrayList<>();
			for (int i = 0; i < round.size(); i++) {
				Block block = round.get(i);
				String message = errors[i];
				if (message == null) {
					continue;
				}
				if (unexpected(message)) {
					throw new PlsqlMappingException("could not tell which fields of " + block.type().bindName()
							+ " are NOT NULL, which Penitent asks PL/SQL before it sends a NULL in one: " + message);
				}
				List<Integer> lines = lines(message, block.fields().size());
				lines.forEach(index -> found.get(block.type()).add(block.fields().get(index)));
				// the errors come in the order of the lines: a list the database may have cut, of as many entries as it
				// keeps, is asked again from the field after the last one it reported, so that none is left unasked
				int last = lines.isEmpty() ? -1 : lines.get(lines.size() - 1);
				if (entries(message) >= MAY_BE_CUT && last < block.fields().size() - 1) {
					List<String> all = pending.get(block.type());
					int from = block.from() + last + 1;
					int end = block.from() + block.fields().size();
					next.addAll(blocks(block.type(), all.subList(from, end), from));
				}
			}
			round.clear();
			round.addAll(next);
		}
		Map<CompositeType, Set<String>> answers = new LinkedHashMap<>();
		found.forEach((type, fields) -> answers.put(type, Collections.unmodifiableSet(fields)));
		Map<String, Set<String>> named = new LinkedHashMap<>();
		answers.forEach((type, fields) -> named.put(type.qualifiedBindName().replace("\"", ""), fields));
		CallLog.notNullFields(named, asked, ROUND, start);
		return answers;
	}

	/** The blocks that ask about {@code fields} of {@code type}, the first one at {@code from} of all its fields. */
	private static List<Block> blocks(CompositeType type, List<String> fields, int from) {
		List<Block> blocks = new ArrayList<>();
		int at = 0;
		while (at < fields.size()) {
			int end = Math.min(at + PER_BLOCK, fields.size());
			String text = block(type, fields.subList(at, end));
			// fewer fields, for names long enough, in bytes, to pass the element's 4,000
			while (end - at > 1 && text.getBytes(StandardCharsets.UTF_8).length > BLOCK_BYTES) {
				end--;
				text = block(type, fields.subList(at, end));
			}
			blocks.add(new Block(type, from + at, List.copyOf(fields.subList(at, end)), text));
			at = end;
		}
		return blocks;
	}

	/** Compiles {@code round}'s blocks in one round trip: each one's errors, or {@code null}. */
	private static String[] run(List<Block> round, Connection connection) {
		BLOCKS.addAndGet(round.size());
		ROUNDS.incrementAndGet();
		try (CallableStatement statement = connection.prepareCall(ROUND)) {
			Array blocks = connection.unwrap(oracle.jdbc.OracleConnection.class).createOracleArray(
					"SYS.ODCIVARCHAR2LIST", round.stream().map(Block::text).toArray(String[]::new));
			statement.setArray(1, blocks);
			statement.registerOutParameter(2, Types.ARRAY, "SYS.ODCIVARCHAR2LIST");
			statement.execute();
			Object[] errors = (Object[]) statement.getArray(2).getArray();
			String[] texts = new String[round.size()];
			for (int i = 0; i < texts.length && i < errors.length; i++) {
				texts[i] = (String) errors[i];
			}
			return texts;
		} catch (SQLException e) {
			throw new PlsqlMappingException("could not tell which fields of "
					+ round.stream().map(b -> b.type().bindName()).distinct().toList() + " are NOT NULL, which Penitent"
					+ " asks PL/SQL before it sends a NULL in one: " + e.getMessage(), e);
		}
	}

	/** The indexes, among a block's {@code size} fields, of the lines the compiler reported, in order. */
	private static List<Integer> lines(String message, int size) {
		SortedSet<Integer> lines = new TreeSet<>();
		Matcher matcher = WRONG_TYPE.matcher(message);
		while (matcher.find()) {
			int index = Integer.parseInt(matcher.group(1)) - FIRST_LINE;
			if (index >= 0 && index < size) {
				lines.add(index);
			}
		}
		return List.copyOf(lines);
	}

	private static int entries(String message) {
		return (int) ENTRY.matcher(message).results().count();
	}

	/** Whether the compiler reported an error that is not {@code PLS-00382}, which the block does not expect. */
	private static boolean unexpected(String message) {
		if (!message.contains("ORA-06550")) {
			return true;
		}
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
