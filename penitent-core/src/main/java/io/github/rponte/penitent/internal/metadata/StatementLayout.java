package io.github.rponte.penitent.internal.metadata;

import java.util.List;

/**
 * How a routine is called (#230): the SQL, and where each value is bound and read, as the dictionary's description
 * gives them; the call's plan holds it. A call binds, registers and reads by the layout, never by an argument's index, so that a call whose SQL is not one placeholder per argument, as an
 * anonymous block around it would be, places its values where its SQL has them.
 *
 * @param statement the statement prepared for the call: {@link CallStatement#sql()} for the driver,
 *        {@link CallStatement#prettySql()} for the call log
 * @param result the position of the return value's output, or {@link Positions#NONE} for a procedure
 * @param arguments one per argument the method gives, in the method's order
 */
public record StatementLayout(CallStatement statement, int result, List<Positions> arguments) {

	public StatementLayout {
		arguments = List.copyOf(arguments);
	}

	/** The positions of the argument at {@code index}, counted from 0, in the method's order. */
	public Positions argument(int index) {
		return arguments.get(index);
	}

	/**
	 * Where an argument's value is bound, {@code in}, and read back, {@code out}: both for an {@code IN OUT}, one for
	 * an {@code IN} or an {@code OUT}. {@link #NONE} where it has none.
	 */
	public record Positions(int in, int out) {

		public static final int NONE = 0;
	}
}
