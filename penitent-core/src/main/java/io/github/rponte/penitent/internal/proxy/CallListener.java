package io.github.rponte.penitent.internal.proxy;

/**
 * What happens in a call's run, as the plan is run (architecture decision 0003): not its compiling, the description
 * and the checks that a first call does before, whose diagnostics are the call log's own. Two kinds of events: a
 * moment, once per run, named by its side, {@code before} or {@code after}; and a fact about one value, once per
 * value, named by what happened to it, {@code bound} or {@code read}. A run has one listener, created as it starts,
 * which {@link RunLog} is; what is around a call listens to it, out of the data's way. Internal: an application's own
 * listener is not proposed. It lives beside the plan it listens to, and the compile's diagnostics stay in
 * {@code CallLog} (#550).
 *
 * <p>A moment's event takes the plan, which names the call, a routine or a block, and holds its SQL: what a listener
 * for timing or metrics needs, without a factory of its own. A value's takes its slot, which names it (#550).
 */
interface CallListener {

	/** Once, as the plan's run starts: the plan was compiled, or kept from a call before. */
	void beforeRun(CallPlan plan);

	/**
	 * A value bound to the statement, before the round trip, as sent to the driver: a parameter's, an {@code IN OUT}'s
	 * or a block's. Once per value.
	 */
	void bound(CallPlan.Slot slot, Object value);

	/** Once, just before the statement goes to the database, when every value bound is known. */
	void beforeRoundTrip(CallPlan plan);

	/** Once, as the statement comes back from the database, before any output is read. */
	void afterRoundTrip(CallPlan plan);

	/** An {@code OUT} value, or a block's output, read from the driver after the round trip. Once per value. */
	void outRead(CallPlan.Slot slot, Object value);

	/** The return value, or a block's {@code :result}, read from the driver after the round trip. */
	void resultRead(Object value);

	/** Once, after the last {@code OUT} value is read. */
	void afterOuts(CallPlan plan);

	/** Once, at the end of a run that succeeded, its outputs read. */
	void afterRun(CallPlan plan);

	/** Once, at the end of a run that failed, with what reaches the caller. */
	void afterRunFailure(CallPlan plan, RuntimeException e);
}
