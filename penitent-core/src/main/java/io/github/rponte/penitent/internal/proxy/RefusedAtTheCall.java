package io.github.rponte.penitent.internal.proxy;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * {@code ORA-06502} that came from the call itself, before the routine ran (#438): a parameter of a constrained
 * subtype refused what was bound to it, a null for a {@code NOT NULL} one, as {@code NATURALN}, {@code POSITIVEN},
 * {@code SIMPLE_INTEGER} or an application's {@code SUBTYPE ... NOT NULL}, or a value out of its range, as 0 for a
 * {@code POSITIVEN}. Oracle says only "value or conversion error", which reads as the routine's own. The dictionary
 * gives the base type alone, {@code NATURALN} as {@code BINARY_INTEGER} as {@code NATURAL}, so the call cannot be
 * refused before it; the failure says what Penitent knows instead, with Oracle's code and message kept.
 *
 * <p>It came from the call when no line of its stack is a stored unit's, {@code ORA-06512: at "SCHEMA.PACKAGE", line
 * 12}, only the call's block's, {@code at line 1}: measured on 12.2, 23ai and 26ai, an {@code IN}, an {@code IN OUT} and
 * an {@code OUT} fail so, before the body runs, and a {@code NULL} the routine returns fails at its own line.
 */
final class RefusedAtTheCall {

	/** {@code ORA-06502}: "PL/SQL: value or conversion error". */
	static final int VALUE_ERROR = 6502;

	/** A line of the stack in a stored unit: {@code ORA-06512: at "SCHEMA.UNIT", line 12}. */
	private static final Pattern STORED_LINE = Pattern.compile("ORA-06512: at \"");

	private RefusedAtTheCall() {
	}

	/**
	 * {@code failure}, saying what Penitent knows when it is such an error; a refusal of the block around the call, of
	 * a key of an {@code INDEX BY VARCHAR2} (#227), as the refusal of its argument; as it is otherwise.
	 */
	static RuntimeException explained(SqlFailure failure, RoutineMetadata routine, Object[] args) {
		SQLException cause = failure.failure().cause();
		String message = String.valueOf(cause.getMessage());
		String refused = refusedByTheBlock(cause.getErrorCode(), message);
		if (refused != null) {
			return new io.github.rponte.penitent.exception.PlsqlMappingException(refused, cause);
		}
		if (cause.getErrorCode() != VALUE_ERROR || STORED_LINE.matcher(message).find()
				|| !message.contains("ORA-06512: at line")) {
			return failure;
		}
		return new SqlFailure(failure.failure().sql(), new SQLException(message.stripTrailing() + "\n"
				+ why(routine, args), cause.getSQLState(), cause.getErrorCode(), cause), failure.failure().phase());
	}

	/**
	 * What the block around the call said refusing a key, the first line of its error after {@code Penitent: }; or
	 * {@code null} if the error is not its: the routine's own, or one a stored unit raised, though of the same code.
	 */
	private static String refusedByTheBlock(int code, String message) {
		String mark = "ORA-" + io.github.rponte.penitent.internal.driver.IndexByText.REFUSED + ": "
				+ io.github.rponte.penitent.internal.driver.IndexByText.MARK;
		if (code != io.github.rponte.penitent.internal.driver.IndexByText.REFUSED || !message.startsWith(mark)
				|| STORED_LINE.matcher(message).find()) {
			return null;
		}
		String said = message.substring(mark.length());
		int end = said.indexOf('\n');
		return (end < 0 ? said : said.substring(0, end)).strip();
	}

	private static String why(RoutineMetadata routine, Object[] args) {
		List<String> nulls = new ArrayList<>();
		List<String> outs = new ArrayList<>();
		List<Argument> parameters = routine.parameters();
		for (int i = 0; i < parameters.size() && i < args.length; i++) {
			Argument parameter = parameters.get(i);
			if (!parameter.isIn()) {
				outs.add(parameter.name());
			} else if ((parameter.isOut() ? ((PlsqlOut<?>) args[i]).get() : args[i]) == null) {
				nulls.add(parameter.name());
			}
		}
		String start = "ORA-06502 came from the call, before " + routine.qualifiedName() + " ran: ";
		if (nulls.isEmpty() && outs.isEmpty()) {
			return start + "no argument was null, so a value out of its parameter's subtype is the likely cause, as 0"
					+ " for a POSITIVEN or -1 for a NATURAL, or a RANGE of the application's, which the dictionary does"
					+ " not tell from its base type.";
		}
		List<String> said = new ArrayList<>();
		if (!nulls.isEmpty()) {
			said.add(names(nulls) + (nulls.size() == 1 ? " was null" : " were null"));
		}
		if (!outs.isEmpty()) {
			said.add(names(outs) + (outs.size() == 1 ? " was an OUT" : " were OUTs"));
		}
		return start + String.join(", and ", said) + ". A parameter of a NOT NULL subtype, as NATURALN, POSITIVEN,"
				+ " SIMPLE_INTEGER or a SUBTYPE ... NOT NULL of the application's, refuses a null this way, an OUT one"
				+ " too, and the dictionary does not tell such a subtype from its base type, so the call could not be"
				+ " refused before it: send a value, or declare the parameter without NOT NULL.";
	}

	private static String names(List<String> names) {
		return names.size() == 1 ? names.get(0)
				: String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
	}
}
