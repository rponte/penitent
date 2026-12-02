package io.github.rponte.penitent.internal.metadata;

import java.util.List;

/**
 * How a routine is called (#230): the SQL, and where each value is bound and read. A call binds, registers and reads
 * by the plan, never by an argument's index, so that a call whose SQL is not one placeholder per argument, as an
 * anonymous block around it would be, places its values where its SQL has them.
 *
 * @param statement the statement prepared for the call: {@link CallStatement#sql()} for the driver,
 *        {@link CallStatement#prettySql()} for the call log
 * @param result the position of the return value's output, or {@link Slot#NONE} for a procedure
 * @param slots one per argument the method gives, in the method's order
 */
public record CallPlan(CallStatement statement, int result, List<Slot> slots) {

	public CallPlan {
		slots = List.copyOf(slots);
	}

	/** The slot of the argument at {@code index}, counted from 0, in the method's order. */
	public Slot slot(int index) {
		return slots.get(index);
	}

	/**
	 * Where an argument's value is bound, {@code in}, and read back, {@code out}: both for an {@code IN OUT}, one for
	 * an {@code IN} or an {@code OUT}. {@link #NONE} where it has none.
	 */
	public record Slot(int in, int out) {

		public static final int NONE = 0;
	}
}
