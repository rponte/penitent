package io.github.rponte.penitent.internal.dialect;

/** Oracle Database 21c: Oracle19's, with what 21c changed. */
public sealed class Oracle21 extends Oracle19 permits Oracle23 {

	static final Oracle21 INSTANCE = new Oracle21();

	Oracle21() {
	}

	@Override
	public int major() {
		return 21;
	}

	@Override
	public boolean hasJsonType() {
		return true;
	}

	@Override
	public boolean bindsJsonOutputAfterBranch() {
		return false;
	}
}
