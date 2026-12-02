package io.github.rponte.penitent.internal.metadata;

import java.util.List;

/**
 * A call's SQL, kept in its parts (#138): {@link #sql()}, on one line, is what the driver gets; {@link #prettySql()},
 * the same SQL laid out for a person, is what the call log shows. Both come from the same parts, so the log never
 * shows other SQL than was sent, as when it cut the text where it found a parenthesis.
 *
 * <p>A direct call, {@code {? = call PKG.F(P_A => ?)}}, or an anonymous block around it, when a carrier needs a
 * variable between the routine and its bind: its declarations, the statements before the call, the call, assigned to
 * a variable or a bind, and the statements after it.
 */
public final class CallStatement {

	/** From this many arguments on, the log shows one per line, the names aligned: one {@code ?} a line says nothing. */
	public static final int ONE_PER_LINE = 3;

	/** An argument as the call names it: the parameter, and what it is given, a {@code ?}, a placeholder or a variable. */
	public record Argument(String name, String value) {
	}

	private final boolean function;
	private final String routine;
	private final List<Argument> arguments;
	private final String head;
	private final String tail;
	// an anonymous block's parts: null for a direct call
	private final List<String> declarations;
	private final List<String> before;
	private final String assignment;
	private final List<String> after;

	private CallStatement(boolean function, String routine, List<Argument> arguments, String head, String tail,
			List<String> declarations, List<String> before, String assignment, List<String> after) {
		this.function = function;
		this.routine = routine;
		this.arguments = List.copyOf(arguments);
		this.head = head;
		this.tail = tail;
		this.declarations = declarations == null ? null : List.copyOf(declarations);
		this.before = before == null ? null : List.copyOf(before);
		this.assignment = assignment;
		this.after = after == null ? null : List.copyOf(after);
	}

	/**
	 * {@code {? = call ...}} for a function, {@code {call ...}} for a procedure; {@code head} and {@code tail} around the
	 * routine's call, as a carrier's conversion of the return value, {@code JSON_SERIALIZE(} and {@code RETURNING CLOB)}.
	 */
	static CallStatement call(boolean function, String routine, List<Argument> arguments, String head, String tail) {
		return new CallStatement(function, routine, arguments, head, tail, null, null, null, null);
	}

	/**
	 * An anonymous block: each declaration and statement with its own {@code ;}; {@code assignment} before the call, as
	 * {@code penitent_r := } or {@code ? := }, or empty for a procedure; {@code head} and {@code tail} around the call,
	 * as a direct call's.
	 */
	static CallStatement block(List<String> declarations, List<String> before, String assignment, String head,
			String routine, List<Argument> arguments, String tail, List<String> after) {
		return new CallStatement(false, routine, arguments, head, tail, declarations, before, assignment, after);
	}

	/** The SQL as the driver gets it, on one line. */
	public String sql() {
		String call = head + routine + argumentsOnOneLine() + tail;
		if (declarations == null) {
			return (function ? "{? = call " : "{call ") + call + "}";
		}
		StringBuilder statements = new StringBuilder();
		for (String statement : before) {
			statements.append(statement).append(' ');
		}
		statements.append(assignment).append(call).append(';');
		for (String statement : after) {
			statements.append(' ').append(statement);
		}
		return "DECLARE " + String.join(" ", declarations) + " BEGIN " + statements + " END;";
	}

	/**
	 * The same SQL for a person: one argument per line from {@value #ONE_PER_LINE} on, the names aligned, and a block one
	 * declaration and statement per line. The call log shows it, a log record per line.
	 */
	public String prettySql() {
		if (declarations == null) {
			return (function ? "{? = call " : "{call ") + head + routine + prettyArguments("") + tail + "}";
		}
		StringBuilder text = new StringBuilder("DECLARE\n");
		for (String declaration : declarations) {
			text.append("  ").append(declaration).append('\n');
		}
		text.append("BEGIN\n");
		for (String statement : before) {
			text.append("  ").append(statement).append('\n');
		}
		text.append("  ").append(assignment).append(head).append(routine).append(prettyArguments("  ")).append(tail)
				.append(";\n");
		for (String statement : after) {
			text.append("  ").append(statement).append('\n');
		}
		return text.append("END;").toString();
	}

	private String argumentsOnOneLine() {
		if (arguments.isEmpty()) {
			return "";
		}
		StringBuilder text = new StringBuilder("(");
		for (int i = 0; i < arguments.size(); i++) {
			text.append(i == 0 ? "" : ", ").append(arguments.get(i).name()).append(" => ").append(arguments.get(i).value());
		}
		return text.append(')').toString();
	}

	private String prettyArguments(String indent) {
		if (arguments.size() < ONE_PER_LINE) {
			return argumentsOnOneLine();
		}
		int width = arguments.stream().mapToInt(a -> a.name().length()).max().orElse(0);
		StringBuilder text = new StringBuilder("(");
		for (int i = 0; i < arguments.size(); i++) {
			Argument argument = arguments.get(i);
			text.append(i == 0 ? "\n" : ",\n").append(indent).append("  ").append(argument.name())
					.append(" ".repeat(width - argument.name().length())).append(" => ").append(argument.value());
		}
		return text.append('\n').append(indent).append(')').toString();
	}
}
