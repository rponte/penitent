package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.log.CallLog;

/**
 * Warns, once per method, that a null PL/SQL {@code BOOLEAN} that a {@code @PlsqlBlock} hands back as its
 * {@code :result} will read as true or false, with driver 23 or later against a database before Oracle
 * 23ai. True and false read right, so the call goes on. A routine's return value, {@code OUT} or
 * {@code IN OUT} is read right there: its call goes through an anonymous block that hands the value back as
 * a number (see {@code Carriers}, #138); a {@code @PlsqlBlock}'s PL/SQL is the user's, and is not rewritten.
 *
 * <p>The cause is in the driver, read in its bytecode and in the bytes on the wire, in 23.26.3 and
 * 23.26.4. For a null bind of type 252 ({@code PLSQL_BOOLEAN}), {@code T4CTTIrxd.marshal} checks the
 * protocol version, and below 17, a database before 23ai, it sends the null as {@code FD 01}, where
 * driver 21 sends a plain null. The database then answers with a one-byte value and the null indicator,
 * and {@code T4CBooleanAccessor} decides by the length alone, discarding the indicator: the null reads
 * as whatever that byte is. Driver 21 has the same accessor, but gets a value of length zero.
 *
 * <p>Nothing on the JDBC side avoids it: a {@code setNull} or a {@code setBoolean} before
 * {@code registerOutParameter}, an {@code IN OUT} with a null, and the connection properties
 * {@code oracle.jdbc.sendBooleanAsNativeBoolean} and {@code oracle.jdbc.sendBooleanInPLSQL} (which, off,
 * break a null going in) all still read true or false. The library cannot see the indicator, so it
 * cannot read the value right either. For a routine, the library converts it in the database; for a
 * block, the ways around it are the user's: the driver of the database's version, or the block handing the
 * value back as {@code VARCHAR2} or {@code NUMBER}, which the library already reads into a {@code Boolean},
 * null included.
 *
 * <p>A {@code BOOLEAN} that only goes in is not affected: it reaches such a database right, null
 * included, which the tests of the parameters show on every driver. {@code NullBooleanOutputTest} pins the driver's behavior: if a
 * future driver fixes it, that test fails, and this class can go.
 */
final class NullBooleanOutputs {

	/**
	 * The methods warned about, each once. A method is checked on each call until then, from the connection's metadata,
	 * with no round trip: the same method may reach a database of 23ai and one before it, through two proxies or a
	 * routing pool, and the first to call must not keep the other from warning (#440).
	 */
	private static final Set<Method> WARNED = ConcurrentHashMap.newKeySet();

	private NullBooleanOutputs() {
	}

	/**
	 * @param what the routine or block and how the BOOLEAN comes back, as in
	 *        {@code "PKG.F returns a BOOLEAN"}
	 */
	static void warnIfMisread(Method method, String what, Connection connection) {
		if (WARNED.contains(method)) {
			return;
		}
		try {
			// the rule of the connection's driver profile, which the carrier of #138 follows too (#457, #562)
			DriverProfile profile = Session.of(connection).driver();
			if (profile.misreadsNullBooleanOutputs() && WARNED.add(method)) {
				// the driver's full version, for the message alone
				CallLog.nullBooleanOutputMisread(what, connection.getMetaData().getDriverVersion(), profile.database());
			}
		} catch (SQLException | RuntimeException e) {
			// only a warning: without the versions, there is nothing to say, and the call goes on
		}
	}
}
