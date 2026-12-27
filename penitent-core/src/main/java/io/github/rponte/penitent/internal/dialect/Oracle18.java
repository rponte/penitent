package io.github.rponte.penitent.internal.dialect;

/** Oracle Database 18c: Oracle12's, with what 18c changed. */
public sealed class Oracle18 extends Oracle12 permits Oracle19 {

	static final Oracle18 INSTANCE = new Oracle18();

	Oracle18() {
	}

	@Override
	public int major() {
		return 18;
	}

	@Override
	public boolean carriesLongInRecord() {
		return true;
	}

	@Override
	public boolean readsLobsOfIndexBy() {
		return true;
	}

	@Override
	public boolean hasQualifiedExpressions() {
		return true;
	}

	@Override
	public boolean readsJsonClobWhole() {
		return true;
	}

	@Override
	public boolean keepsPackageStateAcrossEditions() {
		return true;
	}

	@Override
	public DictionaryQueries dictionary() {
		return DictionaryQueries.ORACLE18;
	}
}
