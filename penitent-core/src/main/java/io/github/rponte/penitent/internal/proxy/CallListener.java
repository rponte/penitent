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
 * <p>The events carry what a call has at hand today, a value's name and the value. They take the call's plan and its
 * slots once the plan holds them (decision 0003, step 4, #550).
 */
interface CallListener {

	/** Once, as the plan's run starts: the plan was compiled, or kept from a call before. */
	void beforeRun();

	/**
	 * A value bound to the statement, before the round trip, as sent to the driver: a parameter's, an {@code IN OUT}'s
	 * or a block's. Once per value.
	 */
	void bound(String name, Object value);

	/** Once, just before the statement goes to the database, when every value bound is known. */
	void beforeRoundTrip();

	/** Once, as the statement comes back from the database, before any output is read. */
	void afterRoundTrip();

	/** An {@code OUT} value, or a block's output, read from the driver after the round trip. Once per value. */
	void outRead(String name, Object value);

	/** The return value, or a block's {@code :result}, read from the driver after the round trip. */
	void resultRead(Object value);

	/** Once, after the last {@code OUT} value is read. */
	void afterOuts();

	/** Once, at the end of a run that succeeded, its outputs read. */
	void afterRun();

	/** Once, at the end of a run that failed, with what reaches the caller. */
	void afterRunFailure(RuntimeException e);
}
