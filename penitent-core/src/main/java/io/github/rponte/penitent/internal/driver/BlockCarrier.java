package io.github.rponte.penitent.internal.driver;

/**
 * A carrier that needs a PL/SQL variable between the routine and the bind, which a {@code {call}} cannot have: the call
 * goes inside an anonymous block, with a local variable of the routine's type for the argument, converted to a type
 * the driver reads right before the call, for an input, and after it, for an output (#138). The plan of the call
 * (see {@code RoutineMetadata.statementLayout}) writes the block and places the binds where it has them.
 */
public interface BlockCarrier extends Carrier {

	/** The variable's PL/SQL type, as {@code BOOLEAN}. */
	String variableType();

	/** The statement that sets {@code variable} from its bind, a {@code ?}, before the call. */
	String input(String variable);

	/** The statement that hands {@code variable} back through its bind, a {@code ?}, after the call. */
	String output(String variable);

	/** Not used in a block: the routine takes the variable. */
	@Override
	default String placeholder() {
		throw new UnsupportedOperationException("a block carrier passes its variable, not a placeholder");
	}

	/** Not used in a block: the return value goes to a variable. */
	@Override
	default String result(String call) {
		throw new UnsupportedOperationException("a block carrier assigns the return value to its variable");
	}
}
