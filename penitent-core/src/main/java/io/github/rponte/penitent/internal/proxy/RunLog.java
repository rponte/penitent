package io.github.rponte.penitent.internal.proxy;

import static io.github.rponte.penitent.internal.log.CallLog.BINDS;
import static io.github.rponte.penitent.internal.log.CallLog.CALLS;
import static io.github.rponte.penitent.internal.log.CallLog.elapsedMillis;
import static io.github.rponte.penitent.internal.log.CallLog.format;
import static io.github.rponte.penitent.internal.log.CallLog.javaName;
import static io.github.rponte.penitent.internal.log.CallLog.lines;
import static io.github.rponte.penitent.internal.log.CallLog.oneLine;
import static io.github.rponte.penitent.internal.log.CallLog.values;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.CallStatement;
import io.github.rponte.penitent.internal.metadata.Dictionary;

/**
 * The log of a call's run, its {@link CallListener}: the call and its SQL as it starts, the values sent before the
 * round trip, the outputs and the result read after it, and how it ended, on {@link CallLog}'s loggers and with its
 * formatting. One per run. It lives beside the plan it listens to; what the compiling finds is logged by
 * {@link CallLog} (#550).
 */
final class RunLog implements CallListener {

	private final long start = System.nanoTime();
	private final List<String[]> sent;
	private final List<String[]> outs;

	private RunLog() {
		boolean trace = BINDS.isTraceEnabled();
		this.sent = trace ? new ArrayList<>() : null;
		this.outs = trace ? new ArrayList<>() : null;
	}

	/** The routine, and its SQL as {@link CallStatement#prettySql()} lays it out: the SQL that was sent. */
	static RunLog routine(String qualifiedName, Method method, CallStatement statement) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Calling routine     : {} <- {}", qualifiedName, javaName(method));
			lines(CALLS, false, "-> SQL", statement.prettySql());
		}
		return new RunLog();
	}

	static RunLog block(Method method, String sql) {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("Calling block       : {}", javaName(method));
			lines(CALLS, false, "-> SQL", sql.strip());
		}
		return new RunLog();
	}

	@Override
	public void bound(String name, Object value) {
		if (sent != null) {
			sent.add(new String[] { name, format(value) });
		}
	}

	@Override
	public void resultRead(Object value) {
		if (BINDS.isTraceEnabled()) {
			lines(BINDS, true, "<- result", format(value));
		}
	}

	@Override
	public void outRead(String name, Object value) {
		if (outs != null) {
			outs.add(new String[] { name, format(value) });
		}
	}

	/** Logged as the run's log is created, by {@link #routine} or {@link #block}, with what each has at hand. */
	@Override
	public void beforeRun() {
		// the plan reaches the listener with #550; until then the factory logs what it has
	}

	/** Nothing to log: the elapsed time is logged as the run ends. */
	@Override
	public void afterRoundTrip() {
	}

	/** All the {@code OUT} values in a single entry, like the values sent. */
	@Override
	public void afterOuts() {
		if (outs != null && !outs.isEmpty()) {
			lines(BINDS, true, "<- OUT values", values(outs));
		}
	}

	/** Before the round trip, because that is when everything that was sent is known. */
	@Override
	public void beforeRoundTrip() {
		if (sent != null) {
			lines(BINDS, true, "-> with bind values", sent.isEmpty() ? "(none)" : values(sent));
		}
	}

	@Override
	public void afterRun() {
		if (CALLS.isDebugEnabled()) {
			CALLS.debug("<- completed        : {} ms", elapsedMillis(start));
		}
	}

	/** One line, without a stack trace: the exception already reaches the caller. */
	@Override
	public void afterRunFailure(RuntimeException e) {
		if (CALLS.isDebugEnabled()) {
			Throwable cause = e instanceof Dictionary.SqlFailure && e.getCause() != null ? e.getCause() : e;
			CALLS.debug("<- failed           : {} ms: {}: {}", elapsedMillis(start), cause.getClass().getSimpleName(),
					oneLine(cause.getMessage()));
		}
	}
}
