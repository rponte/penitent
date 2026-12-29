package io.github.rponte.penitent.internal.dialect;

/**
 * Oracle Database 12c, the oldest the library runs on (#450): 12.2 measured, 12.1 going through without being
 * measured. Oracle11's, with the views of a package's types, which came with 12.1.
 */
public sealed class Oracle12 extends Oracle11 permits Oracle18 {

	static final Oracle12 INSTANCE = new Oracle12();

	Oracle12() {
	}

	@Override
	public int major() {
		return 12;
	}

	@Override
	public boolean hasPlsqlTypeViews() {
		return true;
	}
}
