package io.github.rponte.penitent.internal.dialect;

/** Oracle Database 23ai, and 26ai, which reports 23 as its major version: Oracle21's, with what 23ai changed. */
public final class Oracle23 extends Oracle21 {

	static final Oracle23 INSTANCE = new Oracle23();

	private Oracle23() {
	}

	@Override
	public int major() {
		return 23;
	}

	@Override
	public boolean hasSqlBoolean() {
		return true;
	}

	@Override
	public boolean bindsJsonOutputAfterBranch() {
		return true;
	}
}
