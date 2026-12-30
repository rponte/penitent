package io.github.rponte.penitent.mock.internal;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;

/**
 * Editions on Oracle 11.2, legacy, supported on a best-effort basis (#257, #454): kept apart, so that it can go when
 * 11.2 does. {@code ENABLE EDITIONS} has no {@code FOR} there, and editions every editionable type at once, which
 * {@code penitent-mock-admin-11g.sql} enables; and neither {@code USER_EDITIONED_TYPES} nor
 * {@code USER_USERS.EDITIONS_ENABLED} exists, only {@code DBA_USERS.EDITIONS_ENABLED}, which the schema cannot read
 * without a DBA. The schema tells by its own objects: an editionable one has {@code USER_OBJECTS.EDITION_NAME}
 * {@code NULL} before {@code ENABLE EDITIONS} and the edition it is actual in after, {@code ORA$BASE} at first;
 * measured on 11.2.0.4 EE, as a regular user.
 */
final class Oracle11gEditions {

	/** What {@code ENABLE EDITIONS} editions on Oracle 11.2, as its documentation lists them. */
	private static final Set<String> EDITIONABLE = Set.of("SYNONYM", "VIEW", "FUNCTION", "LIBRARY", "PACKAGE",
			"PACKAGE BODY", "PROCEDURE", "TRIGGER", "TYPE", "TYPE BODY");

	private Oracle11gEditions() {
	}

	/** A database before 12.1: the library refuses one before 11.2 on its own (#684). */
	static boolean isLegacy(Connection connection) throws SQLException {
		return connection.getMetaData().getDatabaseMajorVersion() < 12;
	}

	/**
	 * Every editionable type, when an object of the schema is editioned; none when none is, as before
	 * {@code ENABLE EDITIONS}, or when the schema has no editionable object yet, which cannot tell.
	 */
	static Set<String> editionedTypes(Connection connection) throws SQLException {
		try (PreparedStatement select = connection.prepareStatement(
				"SELECT 1 FROM USER_OBJECTS WHERE EDITION_NAME IS NOT NULL AND ROWNUM = 1");
				ResultSet rows = select.executeQuery()) {
			return rows.next() ? EDITIONABLE : Set.of();
		}
	}
}
