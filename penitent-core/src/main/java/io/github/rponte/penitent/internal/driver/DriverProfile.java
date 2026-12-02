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

	/**
	 * Refuses sending a collection of {@code BOOLEAN} with a driver before 23, which sends each of its elements that
	 * is not null as {@code TRUE}, whatever the Java value, {@code 0} and {@code Boolean.FALSE} included (#197).
	 * Reading one is right with every driver.
	 */
	public static void requireBooleanElementsSent(Connection connection, String collection) {
		String refusal = of(connection).booleanElementsRefusal(collection);
		if (refusal != null) {
			throw new PlsqlMappingException(refusal);
		}
	}

	/**
	 * Why this driver cannot send {@code collection}, a collection of {@code BOOLEAN}, and the ways around it; or
	 * {@code null} from driver 23 on (#224). The ways send numbers, which every driver sends right.
	 */
	public String booleanElementsRefusal(String collection) {
		if (driver >= 23) {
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
		return driver >= 23 && database < 23;
	}

	/** Oracle's JSON type, of 21c, crosses with a type code of the driver's own, which only drivers 21 and later know. */
	public boolean knowsJson() {
		return driver >= 21;
	}

	/** A database with types the driver does not know, such as JSON: a driver before 21 and a database of 21c or later. */
	public boolean olderDriverThanDatabase() {
		return driver < 21 && database >= 21;
	}
}
