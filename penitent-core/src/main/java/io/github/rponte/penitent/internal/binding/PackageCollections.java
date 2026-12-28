package io.github.rponte.penitent.internal.binding;

import java.sql.Connection;
import java.sql.SQLException;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.log.CallLog;
import io.github.rponte.penitent.internal.metadata.TypeDescriptions;
import oracle.jdbc.OracleConnection;

/**
 * A collection declared in a package, of a type of a schema evolved by {@code ALTER TYPE}, which the Oracle driver
 * cannot describe (#653). The driver describes a package's type through the database's
 * {@code DBMS_PICKLER.GET_TYPE_SHAPE}, whose query for the element reads {@code TYPE$} by the element's id in a
 * subquery that expects one row: an evolved type has a row for each of its versions, and the query fails with
 * {@code ORA-01427}, whether the collection is sent or read, empty too, with every driver, measured on 12.2 and 26ai
 * with drivers 19 and 23. The element alone and a schema collection of it are described.
 *
 * <p>The dictionary does not tell such a type to every user: {@code ALL_TYPE_VERSIONS} lists the application's own
 * types' versions, not {@code SYS.AQ$_AGENT}'s. So the driver itself is asked, once per collection while the proxy
 * lives, for each package collection of a schema's type the call builds or reads, before any call and by
 * {@code validate}: it is the description the call would ask for, which the connection then keeps. A call that meets
 * the failure anyway, of a type evolved after it was asked, has it explained, see {@link #explained}.
 */
public final class PackageCollections {

	/** {@code ORA-01427}: a single-row subquery that returned more than one row. */
	static final int SEVERAL_VERSIONS = 1427;

	private PackageCollections() {
	}

	/**
	 * Fails if the driver cannot describe {@code collection}, or a collection it holds at any depth, declared in a
	 * package and of a schema's type; {@code what} is where it is, as {@code P_VALUE of SCHEMA.PKG.ROUTINE}, and
	 * {@code field} whether it is a RECORD's or an OBJECT's attribute, which the Java type may leave out.
	 */
	public static void requireDescribable(CollectionType collection, String what, boolean field,
			Connection connection, TypeDescriptions types) {
		for (CollectionType level = collection; level != null; level = level.collectionElement()) {
			CollectionType asked = level;
			if (asked.holdsSchemaTypeInPackage()
					&& !types.describable(asked.bindName(), () -> describes(connection, asked))) {
				throw new PlsqlMappingException(what + ": " + shown(asked) + ", a collection declared in a package, of "
						+ elementOf(asked) + ", cannot be sent nor read: " + WHY + wayOut(field));
			}
		}
	}

	/**
	 * {@code e}, a failure binding {@code what} or registering it as an output, explained if it is the driver's failing
	 * to describe a package collection of an evolved type, as a type evolved after the call's types were checked;
	 * {@code e} itself otherwise.
	 */
	public static SQLException explained(SQLException e, String what) {
		if (e.getErrorCode() == SEVERAL_VERSIONS) {
			throw new PlsqlMappingException(what + ": the Oracle driver could not describe a collection it holds, which"
					+ " cannot be sent nor read: " + WHY + wayOut(true), e);
		}
		return e;
	}

	private static final String WHY = "the driver describes such a collection through the database's DBMS_PICKLER,"
			+ " which fails with ORA-01427 when the element is a type evolved by ALTER TYPE, of which the database keeps"
			+ " a version for each change";

	private static String wayOut(boolean field) {
		return ". Take a schema collection of the same element in a routine of the application, CREATE TYPE ... AS"
				+ " TABLE OF the element, and fill this one from it in PL/SQL"
				+ (field ? "; or, if it is a field the call does not need, leave it out of the Java type with"
						+ " @PlsqlIgnoreAttributes" : "");
	}

	/** Whether the driver describes {@code collection}: {@code null} if it fails otherwise, which says neither. */
	private static Boolean describes(Connection connection, CollectionType collection) {
		long start = System.nanoTime();
		String name = shown(collection);
		try {
			connection.unwrap(OracleConnection.class).createOracleArray(
					TypeNameIntegration.collectionNameOf(connection, collection.bindName()), new Object[0]);
			CallLog.driverDescribes(name, "yes", start);
			return true;
		} catch (SQLException e) {
			boolean versions = e.getErrorCode() == SEVERAL_VERSIONS;
			CallLog.driverDescribes(name, versions ? "no, ORA-01427" : "not known, " + e.getMessage(), start);
			return versions ? false : null;
		} catch (DriverFailure e) {
			CallLog.driverDescribes(name, "not known, " + e.getMessage(), start);
			return null;
		}
	}

	private static String shown(CollectionType collection) {
		return collection.bindName().replace("\"", "");
	}

	private static String elementOf(CollectionType collection) {
		return collection.compositeElement() != null
				? collection.compositeElement().qualifiedBindName().replace("\"", "")
				: shown(collection.collectionElement());
	}
}
