package io.github.rponte.penitent.mock.internal;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/**
 * The object types the current schema editions, as the schema itself can read them, without a DBA: from
 * {@code USER_EDITIONED_TYPES}, from Oracle 12.1 on; on 11.2, which lacks it, as {@link Oracle11gEditions} tells.
 */
final class EditionedTypes {

	private EditionedTypes() {
	}

	static Set<String> of(Connection connection) throws SQLException {
		if (Oracle11gEditions.isLegacy(connection)) {
			return Oracle11gEditions.editionedTypes(connection);
		}
		Set<String> types = new HashSet<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT OBJECT_TYPE FROM USER_EDITIONED_TYPES");
				ResultSet rows = select.executeQuery()) {
			while (rows.next()) {
				types.add(rows.getString(1));
			}
		}
		return types;
	}

	/** The admin script for the database of {@code connection}: Oracle 11.2 has one of its own. */
	static String adminScript(Connection connection) throws SQLException {
		return Oracle11gEditions.isLegacy(connection) ? Scripts.ADMIN_11G : Scripts.ADMIN;
	}
}
