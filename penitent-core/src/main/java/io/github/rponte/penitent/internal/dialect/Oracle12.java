package io.github.rponte.penitent.internal.dialect;

/**
 * Oracle Database 12c, the oldest the library runs on (#450): 12.2 measured, 12.1 going through without being
 * measured. What later versions add, each overrides.
 */
public sealed class Oracle12 implements OracleDialect permits Oracle18 {

	static final Oracle12 INSTANCE = new Oracle12();

	Oracle12() {
	}

	@Override
	public int major() {
		return 12;
	}

	@Override
	public boolean hasJsonType() {
		return false;
	}

	@Override
	public boolean hasSqlBoolean() {
		return false;
	}

	@Override
	public boolean carriesLongInRecord() {
		return false;
	}

	@Override
	public boolean readsLobsOfIndexBy() {
		return false;
	}

	@Override
	public boolean hasQualifiedExpressions() {
		return false;
	}

	@Override
	public boolean bindsJsonOutputAfterBranch() {
		return true;
	}

	@Override
	public boolean readsJsonClobWhole() {
		return false;
	}

	@Override
	public boolean keepsPackageStateAcrossEditions() {
		return false;
	}

	@Override
	public DictionaryQueries dictionary() {
		return DictionaryQueries.ORACLE12;
	}

	@Override
	public String toString() {
		return "Oracle " + major();
	}
}
