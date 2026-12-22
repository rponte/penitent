package io.github.rponte.penitent.internal.log;

/**
 * What happens in a call, as it runs (architecture decision 0003). Two kinds of events: a moment, once per call, named
 * by its side, {@code before} or {@code after}; and a fact about one value, once per value, named by what happened to
 * it, {@code bound} or {@code read}. A call has one listener, created as it starts, which {@link CallLog} is; what is around a call listens
 * to it, out of the data's way. Internal: an application's own listener is not proposed.
 *
 * <p>The events carry what a call has at hand today, a value's name and the value. They take the call's plan and its
 * slots once the plan holds them (decision 0003, step 3).
 */
public interface CallListener {

	/**
	 * A value bound to the statement, before the execution, as sent to the driver: a parameter's, an {@code IN OUT}'s
	 * or a block's. Once per value.
	 */
	void bound(String name, Object value);

	/** Once, just before the execution, when every value bound is known. */
	void beforeExecute();

	/** An {@code OUT} value, or a block's output, read from the driver after the execution. Once per value. */
	void outRead(String name, Object value);

	/** The return value, or a block's {@code :result}, read from the driver after the execution. */
	void resultRead(Object value);

	/** Once, after the last {@code OUT} value is read. */
	void afterOuts();

	/** Once, at the end of a call that succeeded, its outputs read. */
	void afterSuccess();

	/** Once, at the end of a call that failed, with what reaches the caller. */
	void afterFailure(RuntimeException e);
}
