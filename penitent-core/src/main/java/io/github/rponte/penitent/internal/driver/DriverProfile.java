package io.github.rponte.penitent.internal.driver;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;

/**
 * The major versions of the driver and of the database of a connection, and what follows from them. It is read for
 * each call, not kept: the same proxy may serve connections of different pools, and so of different drivers or
 * databases. Reading it costs no round trip: the driver knows both versions once connected.
 *
 * @param driver the driver's major version, such as 19, 21 or 23
 * @param database the database's major version, such as 19, 21 or 23
 */
public record DriverProfile(int driver, int database) {

	/** The profile of the connection; a failure to read it is a failure of the call's preparation. */
	public static DriverProfile of(Connection connection) {
		try {
			DatabaseMetaData metadata = connection.getMetaData();
			return new DriverProfile(metadata.getDriverMajorVersion(), metadata.getDatabaseMajorVersion());
		} catch (SQLException e) {
			throw new SqlFailure(null, e, PlsqlFailure.Phase.PREPARATION);
		}
	}

	/** The oldest driver the library runs on: the build runs every artifact of drivers 19, 21 and 23. */
	public static final int MINIMUM_DRIVER = 19;

	/**
	 * The oldest database the library runs on, by major version (#450): 12, as 12.1 has the {@code ALL_PLSQL_TYPES},
	 * {@code ALL_PLSQL_TYPE_ATTRS} and {@code ALL_PLSQL_COLL_TYPES} a package's types are read from, new in 12.1.0.1.
	 * 12.2 is the oldest measured; 12.1 goes through, not measured. Oracle 11.2 has editions, of types too, but
	 * enables them for every editionable type at once, without the {@code FOR} of 12.1 the mocks write: that is #454.
	 */
	public static final int MINIMUM_DATABASE = 12;

	/**
	 * Refuses the connection's driver if it is older than {@link #MINIMUM_DRIVER} (#400), and its database if older
	 * than {@link #MINIMUM_DATABASE} (#450), before anything runs on the connection. Measured with driver 12.2 on Oracle
	 * 12.2, such a driver failed on every cursor, which it cannot register as {@code Types.REF_CURSOR}, on every JSON
	 * value, without {@code oracle.sql.json}, and on the mocks' {@code verify}, and read an {@code INDEX BY} and a
	 * {@code CHAR} output back as nulls, without an error. Oracle 11.2 has none of the views a package's types are read
	 * from, as Oracle documents. Read from the connection's metadata, without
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
	 * Why a database of version {@code major}.{@code minor} is refused, or {@code null} from
	 * {@link #MINIMUM_DATABASE} on.
	 */
	public static String databaseRefusal(int major, int minor) {
		if (major >= MINIMUM_DATABASE) {
			return null;
		}
		return "Penitent needs Oracle Database 12.1 or later, and the connection's is " + major + "." + minor
				+ ": it has no ALL_PLSQL_TYPES, ALL_PLSQL_TYPE_ATTRS nor ALL_PLSQL_COLL_TYPES, which a package's types"
				+ " are read from. Oracle 12.2 and later are measured; Oracle Database " + major + "." + minor
				+ " is not supported yet";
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
