package io.github.rponte.penitent.internal.dialect;

/**
 * What varies between Oracle Database's versions, answered as named facts and small strategies rather than by
 * comparing a version where each is needed (architecture decision 0002, step 5; #562). One singleton class per major
 * version, each inheriting the one before and overriding what changed, so that a version's differences are read in
 * one class; Oracle 11g becomes a class of its own. The driver is not part of it: its facts are
 * {@link io.github.rponte.penitent.internal.driver.DriverProfile}'s, an axis of their own, beside the dialect, in a
 * {@link Session}.
 */
public sealed interface OracleDialect permits Oracle12 {

	/** The database's major version, as the driver gives it without a round trip. */
	int major();

	/** Oracle's {@code JSON} type, a type of its own, which came with 21c. */
	boolean hasJsonType();

	/**
	 * A {@code BOOLEAN} in SQL, as well as in PL/SQL: an OBJECT's attribute, a column, which came with 23ai; before it,
	 * only PL/SQL has one, and driver 23 reads a {@code NULL} one that comes back wrong (#138).
	 */
	boolean hasSqlBoolean();

	/**
	 * A {@code LONG} field of a RECORD, which 12.2 does not carry: read, from a few hundred bytes on, it failed with
	 * {@code ORA-00600} on the server, which closed the connection, and sent, with {@code ORA-17072} (#341). From 18c on.
	 */
	boolean carriesLongInRecord();

	/**
	 * A LOB an {@code INDEX BY} holds, read when the routine hands it back: 12.2 frees it first, so reading it, a
	 * {@code CLOB}, an {@code NCLOB}, a {@code BLOB} or an OBJECT's attribute, fails with {@code ORA-22922}, whatever
	 * the driver, as a list or with its keys; 26ai reads it (#643). Sending one works on both.
	 */
	boolean readsLobsOfIndexBy();

	/**
	 * A {@code JSON} bound as an output, an {@code OUT}, an {@code IN OUT} or a return value, in a block that branches
	 * before the call, as an {@code INDEX BY VARCHAR2}'s does: 21c fails with {@code ORA-00600 [kollAdjustDuration -
	 * compile time VBL, run time RBL]}, with drivers 21 and 23 (#315, #227), and the call takes it as text instead, as
	 * with driver 19; 26ai runs it. A database without {@code JSON} has none to bind.
	 */
	boolean bindsJsonOutputAfterBranch();

	/** The qualified expressions of a RECORD and an {@code INDEX BY}, from 18c on, which a stub writes (#344). */
	boolean hasQualifiedExpressions();

	/**
	 * {@code JSON_OBJECT_T.get_Clob} giving a string whole, from 18c on: 12.2 gave an empty CLOB past 512 characters,
	 * so that the mocks compare two documents by their bytes there (#381).
	 */
	boolean readsJsonClobWhole();

	/**
	 * A package's state kept apart across editions, from 18c on: on 12.2 a package's state crossed from one test's
	 * edition to the next, which the mocks reset (#388). Measured on 12.2.0.1 alone.
	 */
	boolean keepsPackageStateAcrossEditions();

	/** The SQL of the data dictionary's queries that varies by version (#354, #360, #393). */
	DictionaryQueries dictionary();

	/**
	 * The dialect of a database of {@code major} version: the latest whose version is not above it, as 22 is 21's. A
	 * version before 12 is refused before a dialect is chosen (#450), and is 12's here.
	 */
	static OracleDialect of(int major) {
		if (major >= 23) {
			return Oracle23.INSTANCE;
		}
		if (major >= 21) {
			return Oracle21.INSTANCE;
		}
		if (major >= 19) {
			return Oracle19.INSTANCE;
		}
		return major >= 18 ? Oracle18.INSTANCE : Oracle12.INSTANCE;
	}
}
