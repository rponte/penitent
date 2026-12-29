package io.github.rponte.penitent.internal.dialect;

/**
 * Oracle Database 11g, 11.2, which the library still refuses (#450): what it lacks that 12c has, as the views of a
 * package's types (#451), so that the way it is read is ready, and proved on 12.2, before 11.2 runs. What later
 * versions add, each overrides.
 */
public sealed class Oracle11 implements OracleDialect permits Oracle12 {

	static final Oracle11 INSTANCE = new Oracle11();

	Oracle11() {
	}

	@Override
	public int major() {
		return 11;
	}

	@Override
	public boolean hasPlsqlTypeViews() {
		return false;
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
