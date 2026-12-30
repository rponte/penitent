package io.github.rponte.penitent.internal.driver;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;

/**
 * The major versions of the driver and of the database of a connection, and the driver's facts, named, that follow
 * from them, a fact of the pair asking the database's dialect for its half (#562). A connection's is its
 * {@code Session}'s, read once per physical connection: the same proxy may serve connections of different pools, and
 * so of different drivers or databases, each with its own. Reading it costs no round trip.
 *
 * @param driver the driver's major version, such as 19, 21 or 23
 * @param database the database's major version, such as 19, 21 or 23
 */
public record DriverProfile(int driver, int database) {


	/** The oldest driver the library runs on: the build runs every artifact of drivers 19, 21 and 23. */
	public static final int MINIMUM_DRIVER = 19;

	/**
	 * The oldest database the library runs on, by major version (#450), with {@link #MINIMUM_DATABASE_MINOR}: 11.2,
	 * the oldest measured (#684). 11.1 never was. 12.1 goes through, not measured. Oracle 11.2 has none of the views a
	 * package's types are read from, which came with 12.1: its dialect reads them from {@code ALL_ARGUMENTS} (#451).
	 */
	public static final int MINIMUM_DATABASE = 11;

	/** The oldest minor version of {@link #MINIMUM_DATABASE} the library runs on: 11.2 (#684). */
	public static final int MINIMUM_DATABASE_MINOR = 2;

	/**
	 * Refuses the connection's driver if it is older than {@link #MINIMUM_DRIVER} (#400), and its database if older
	 * than 11.2 (#450, #684), before anything runs on the connection. Measured with driver 12.2 on Oracle
	 * 12.2, such a driver failed on every cursor, which it cannot register as {@code Types.REF_CURSOR}, on every JSON
	 * value, without {@code oracle.sql.json}, and on the mocks' {@code verify}, and read an {@code INDEX BY} and a
	 * {@code CHAR} output back as nulls, without an error. Read from the connection's metadata, without
	 * a round trip, as the pool may have loaded another driver than the classpath the library sees;
	 * {@link DriverBoundary} asks it on the connection's first use, and the mocks as they begin.
	 */
	public static void requireSupported(Connection connection) {
		try {
			DatabaseMetaData metadata = connection.getMetaData();
			int major = metadata.getDriverMajorVersion();
			String refusal = major >= MINIMUM_DRIVER ? null
					: driverRefusal(major, metadata.getDriverVersion(), "the connection's");
			if (refusal == null) {
				refusal = databaseRefusal(metadata.getDatabaseMajorVersion(), metadata.getDatabaseMinorVersion());
			}
			if (refusal != null) {
				throw new PlsqlMappingException(refusal);
			}
		} catch (SQLException e) {
			throw new SqlFailure(null, e, PlsqlFailure.Phase.PREPARATION);
		}
	}

	/**
	 * Why a database of version {@code major}.{@code minor} is refused, or {@code null} from 11.2 on.
	 */
	public static String databaseRefusal(int major, int minor) {
		if (major > MINIMUM_DATABASE || major == MINIMUM_DATABASE && minor >= MINIMUM_DATABASE_MINOR) {
			return null;
		}
		return "Penitent needs Oracle Database " + MINIMUM_DATABASE + "." + MINIMUM_DATABASE_MINOR
				+ " or later, and the connection's is " + major + "." + minor + ": Oracle " + MINIMUM_DATABASE + "."
				+ MINIMUM_DATABASE_MINOR + " is the oldest the library is measured on, and Oracle Database " + major
				+ "." + minor + " is not supported";
	}

	/** Whether the classpath's driver was found supported, so that each proxy created after it does not ask again. */
	private static volatile boolean classpathDriverSupported;

	/**
	 * Refuses the driver on the library's classpath if it is older than {@link #MINIMUM_DRIVER}, when a proxy is
	 * created, so that an application on such a driver fails as it starts rather than on its calls; each connection
	 * is checked again (see {@link #requireSupported}). Without a driver the library can load, nothing to check.
	 */
	public static void requireSupportedDriverOnTheClasspath() {
		if (classpathDriverSupported) {
			return;
		}
		int major;
		String version;
		try {
			major = new oracle.jdbc.OracleDriver().getMajorVersion();
			version = oracle.jdbc.OracleDriver.getDriverVersion();
		} catch (LinkageError e) {
			return;
		}
		String refusal = driverRefusal(major, version, "the classpath's");
		if (refusal != null) {
			throw new PlsqlMappingException(refusal);
		}
		classpathDriverSupported = true;
	}

	/**
	 * Why the driver of major version {@code major}, {@code version} in full, is refused, {@code whose} saying where
	 * it was found; or {@code null} from {@link #MINIMUM_DRIVER} on. The drivers to use follow Oracle's JDBC
	 * interoperability matrix: drivers 19 and 21 for Database 12.1 and later, which Oracle supported, and driver 23 for
	 * 19c and later.
	 */
	public static String driverRefusal(int major, String version, String whose) {
		if (major >= MINIMUM_DRIVER) {
			return null;
		}
		return "Penitent needs the Oracle JDBC driver " + MINIMUM_DRIVER + " or later, and " + whose + " is " + version
				+ ": an older driver fails on cursors, JSON and the mocks' verify, and reads an INDEX BY back as nulls."
				+ " Use driver 19 or 21, as ojdbc8, ojdbc10 or ojdbc11, which Oracle lists for Database 12.1 and later,"
				+ " or driver 23, as ojdbc17, ojdbc11 or ojdbc8, for Database 19c and later";
	}


	/**
	 * Refuses sending {@code collection}, a collection of {@code BOOLEAN}, with a driver that does not send its
	 * elements right (#224), {@code where} naming what sends it, or {@code null}: the one refusal of every path that
	 * sends one, a parameter, an attribute, an element and a block's bind (#562).
	 */
	public void requireBooleanElementsSent(String where, String collection) {
		String refusal = booleanElementsRefusal(collection);
		if (refusal != null) {
			throw new PlsqlMappingException(where == null ? refusal : where + ": " + refusal);
		}
	}

	/** Whether the driver sends each element of a collection of {@code BOOLEAN} right: from 23 on (#224). */
	public boolean sendsBooleanElements() {
		return driver >= 23;
	}

	/**
	 * Why this driver cannot send {@code collection}, a collection of {@code BOOLEAN}, and the ways around it; or
	 * {@code null} from driver 23 on (#224). The ways send numbers, which every driver sends right.
	 */
	public String booleanElementsRefusal(String collection) {
		if (sendsBooleanElements()) {
			return null;
		}
		return collection.replace("\"", "") + " is a collection of BOOLEAN, and driver " + driver + " sends each of its"
				+ " elements that is not null as TRUE, whatever the Java value. Send it with driver 23 or later; or, with"
				+ " any driver, as numbers: through a routine that takes a collection of NUMBER, as SYS.ODCINUMBERLIST,"
				+ " and builds the collection of BOOLEAN in PL/SQL, or through a @PlsqlBlock that does the same. Reading"
				+ " it is right with every driver";
	}

	/**
	 * Driver 23 or later before Oracle 23ai, which reads a {@code NULL} PL/SQL {@code BOOLEAN} that comes back as
	 * {@code false}: the driver sends the null in a format of its own and then reads the answer by its length, without
	 * the null indicator the database sends (#138).
	 */
	public boolean misreadsNullBooleanOutputs() {
		return driver >= 23 && !dialect().hasSqlBoolean();
	}

	/**
	 * Whether the connection binds a PL/SQL {@code BOOLEAN}, as {@code OracleTypes.PLSQL_BOOLEAN}: from Oracle 12c on
	 * (#452). Oracle 11.2 refuses it with {@code ORA-17299}, "PL/SQL Boolean type not supported for this database
	 * version", with drivers 19, 21 and 23, measured (#453). The PL/SQL Language Reference of 12.1 says, in its changes,
	 * that a value of a PL/SQL-only type, such as {@code BOOLEAN}, could not be bound from a client before 12c, and can
	 * be bound to an anonymous block from 12c on; the driver's side, {@code PLSQL_BOOLEAN}, came with driver 12.2, older
	 * than any the library takes. 12.1 is not measured, and takes the native bind, as documented.
	 */
	public boolean bindsPlsqlBoolean() {
		return database >= 12;
	}

	/**
	 * Whether the driver binds a type a package declares, a RECORD or a {@code %ROWTYPE}, as a {@code Struct} it asks
	 * the database to describe: from Oracle 12.1 on (#452). The JDBC Developer's Guide of 19c, "Using PL/SQL Types":
	 * "Starting from Oracle Database 12c Release 1 (12.1), you can map schema-level PL/SQL types as generic
	 * java.sql.Struct type"; on 11.2 every driver fails to describe one, with {@code ORA-17060}, measured (#453). There a
	 * routine's RECORD goes field by field, through a variable of its type in the call's block.
	 */
	public boolean bindsPackageTypes() {
		return database >= 12;
	}

	/**
	 * Refuses a PL/SQL {@code BOOLEAN} that a {@code @PlsqlBlock} binds, {@code what} naming it, when the database does
	 * not bind one (see {@link #bindsPlsqlBoolean()}). A routine's goes as a number, through a variable the library
	 * declares around the call; a block's PL/SQL is the user's, which the library never rewrites, and a number sent in
	 * the place of a {@code BOOLEAN} would be a guess at what the block does with it (#452).
	 */
	public void requirePlsqlBooleanBound(String what) {
		if (bindsPlsqlBoolean()) {
			return;
		}
		throw new PlsqlMappingException(what + " is a PL/SQL BOOLEAN, which Oracle binds from 12c on, and this database"
				+ " is Oracle " + database + ": send it as a number, with @PlsqlBoolean(trueValue = \"1\", falseValue = \"0\")"
				+ " on the parameter, and make the BOOLEAN in the block, as in v := (:flag = 1); and hand one back as a"
				+ " number too, as in :flag := CASE WHEN v THEN 1 WHEN NOT v THEN 0 END, read into a Boolean with the same"
				+ " annotation");
	}

	/** The database's dialect, by its major version: what the database's side of a fact of the pair asks (#562). */
	public io.github.rponte.penitent.internal.dialect.OracleDialect dialect() {
		return io.github.rponte.penitent.internal.dialect.OracleDialect.of(database);
	}

	/** Oracle's JSON type, of 21c, crosses with a type code of the driver's own, which only drivers 21 and later know. */
	public boolean knowsJson() {
		return driver >= 21;
	}

	/** A database with types the driver does not know, such as JSON: a driver before 21 and a database of 21c or later. */
	public boolean olderDriverThanDatabase() {
		return !knowsJson() && dialect().hasJsonType();
	}
}
