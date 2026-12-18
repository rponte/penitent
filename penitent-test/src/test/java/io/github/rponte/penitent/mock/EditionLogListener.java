package io.github.rponte.penitent.mock;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Prints, once the tests of this JVM have run, the database's log of each edition that got ORA-38802 (#480): while
 * the test run still writes to its report, which a shutdown hook would be too late for.
 */
public class EditionLogListener implements LauncherSessionListener {

	private static final AtomicBoolean PRINTED = new AtomicBoolean();

	@Override
	public void launcherSessionClosed(LauncherSession session) {
		OracleUnderTest oracle = TestDatabase.started();
		if (oracle != null && PRINTED.compareAndSet(false, true)) {
			oracle.printEditionsGone();
		}
	}
}
