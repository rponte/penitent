package io.github.rponte.penitent.internal.dialect;

/** Oracle Database 19c: Oracle18's, with what 19c changed. */
public sealed class Oracle19 extends Oracle18 permits Oracle21 {

	static final Oracle19 INSTANCE = new Oracle19();

	Oracle19() {
	}

	@Override
	public int major() {
		return 19;
	}

	@Override
	public DictionaryQueries dictionary() {
		return DictionaryQueries.ORACLE19;
	}
}
