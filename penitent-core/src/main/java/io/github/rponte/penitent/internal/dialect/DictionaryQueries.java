package io.github.rponte.penitent.internal.dialect;

import java.util.Collections;

/**
 * The SQL Penitent writes to read the data dictionary, where it varies between versions (#562): each method one
 * statement's part, or the way it reads, measured on the version that needs it, and handed out by
 * {@link OracleDialect#dictionary()}. Before 18c, Oracle 12.2 reads the CDB views through PX servers and does not push
 * a list of binds or of objects' numbers into them (#354, #360, #378), and its {@code ALL_ARGUMENTS} has no
 * {@code TYPE_OBJECT_TYPE} (#339); before 19c, a session that compares linguistically reads the dictionary slowly
 * (#393, #415, #430).
 */
public final class DictionaryQueries {

	/** Oracle 12c's: serial CDB views, a collection of names, one object at a time, and binary reads. */
	static final DictionaryQueries ORACLE12 = new DictionaryQueries(true, true);

	/** Oracle 18c's: what 12.2 did not push, it does; a linguistic session still reads in binary. */
	static final DictionaryQueries ORACLE18 = new DictionaryQueries(false, true);

	/** Oracle 19c's, and later: the binds as they are, in a session of any comparison. */
	static final DictionaryQueries ORACLE19 = new DictionaryQueries(false, false);

	/**
	 * The hint that reads the CDB views serially (#354). On Oracle 12.2, a container database reads
	 * {@code ALL_ARGUMENTS} and {@code ALL_PROCEDURES} in parallel, through PX servers, whose waits {@code V$SQL} does
	 * not count; 19.19 on premises reads {@code ALL_PROCEDURES} so too (#674). A hint the database does not know is
	 * ignored, never an error.
	 */
	private static final String SERIAL_CDB_VIEWS = "OPT_PARAM('_px_cdb_view_enabled' 'false')";

	private final boolean before18;
	private final boolean readsInBinary;

	private DictionaryQueries(boolean before18, boolean readsInBinary) {
		this.before18 = before18;
		this.readsInBinary = readsInBinary;
	}

	/** {@code hints} as a query's hint, which 12.2 needs to read its dictionary's indexes (#360); nothing from 18c on. */
	public String hinted(String hints) {
		return before18 ? "/*+ " + hints + " */" : "";
	}

	/** The hint that reads the CDB views serially, on 12.2; nothing from 18c on. */
	public String serialHint() {
		return before18 ? "/*+ " + SERIAL_CDB_VIEWS + " */" : "";
	}

	/**
	 * The hint of the query of the routines' signatures: {@code NO_EXPAND}, and serially on every version. Its count
	 * of versions reads {@code ALL_PROCEDURES} through 12 PX servers on 19c on premises too, 19.19 EE in a container
	 * database, not on the 19c Autonomous Database, 23ai and 26ai, whose plans are serial anyway (#674).
	 */
	public String signaturesHint() {
		return "/*+ NO_EXPAND " + SERIAL_CDB_VIEWS + " */";
	}

	/**
	 * Whether the names of routines go as one bind of a collection, {@code SYS.ODCIVARCHAR2LIST}, which 12.2 pushes
	 * into the CDB view, where it did not push a list of binds and read every argument of the database (#354); from
	 * 18c on, one bind for each name.
	 */
	public boolean bindsNamesAsCollection() {
		return before18;
	}

	/** Where the queries take {@code count} names: the collection's, or a bind for each. */
	public String namesIn(int count) {
		return before18 ? "select column_value from table(?)" : String.join(", ", Collections.nCopies(count, "?"));
	}

	/** Whether several objects' numbers can be read by at once: 12.2 does not push a list of them into its views. */
	public boolean readsSeveralObjectsByNumber() {
		return !before18;
	}

	/**
	 * Whether a routine's versions are counted by its object's number, which 12.2 reads in about 40 buffer gets
	 * against about 2,500 by the owner and the names; from 18c on, by the names, which cost about the same (#378).
	 */
	public boolean countsVersionsByObject() {
		return before18;
	}

	/**
	 * Whether {@code ALL_ARGUMENTS} has {@code TYPE_OBJECT_TYPE}, which names nothing for a type named through a
	 * synonym (#287): from 18c on; 12.2 has no such column (#339), and the name is looked up among the synonyms.
	 */
	public boolean hasArgumentTypeObjectType() {
		return !before18;
	}

	/**
	 * Whether a query of the synonyms and of the dependencies is read in binary, {@code NLS_COMP} switched and back,
	 * which a session that compares linguistically reads slowly before 19c (#393, #430).
	 */
	public boolean readsInBinary() {
		return readsInBinary;
	}
}
