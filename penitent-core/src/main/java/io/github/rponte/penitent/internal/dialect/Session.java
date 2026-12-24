package io.github.rponte.penitent.internal.dialect;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.internal.driver.DriverBoundary;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import oracle.jdbc.OracleConnection;

/**
 * What a connection is, known as it is first used and kept for as long as its physical connection lives (#562): its
 * driver's profile and its database's dialect, the two axes of what varies between versions. A physical connection
 * keeps its session across the leases of a pool, which hand out a wrapper of their own each time; the same proxy may
 * serve pools of different drivers and databases, each connection with its own session.
 *
 * <p>Read from the driver's metadata, without a round trip. What costs one, as the national character set, is read
 * once per physical connection, when first asked, by the fact that needs it. Only what the physical connection cannot
 * change is kept: what a session can, as its time zone, its {@code NLS} settings or its current schema, is read where
 * it is needed, on each call.
 */
public final class Session {

	/** Each physical connection's session, by the driver's own connection, dropped with it. */
	private static final Map<Object, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap<>());

	/** A national character set not read yet: a failure to read one, -1, is not kept, and is read again when asked. */
	private static final int UNREAD = -2;

	private final DriverProfile driver;
	private final OracleDialect dialect;
	private final int charset;
	private volatile int nationalCharset = UNREAD;

	private Session(DriverProfile driver, OracleDialect dialect, int charset) {
		this.driver = driver;
		this.dialect = dialect;
		this.charset = charset;
	}

	/** The session of {@code connection}'s physical connection: the one kept, or read and kept now. */
	public static Session of(Connection connection) {
		Object physical = physicalOf(connection);
		Session known = SESSIONS.get(physical);
		if (known != null) {
			return known;
		}
		Session read = read(connection);
		Session raced = SESSIONS.putIfAbsent(physical, read);
		return raced != null ? raced : read;
	}

	/** The driver's profile: its major version, and its database's, which the driver's facts depend on. */
	public DriverProfile driver() {
		return driver;
	}

	/** The database's dialect, by its major version. */
	public OracleDialect dialect() {
		return dialect;
	}

	/**
	 * The database's character set's id, which a text goes in (#460), read as the session is, from the driver, without
	 * a round trip; or -1 when the connection did not give it. A database's, not a session's: no {@code ALTER SESSION}
	 * changes it. Read with the session, so that a check of a value asks the session alone, with no connection
	 * (#573): a -1 is kept with it, where it was read again on each ask.
	 */
	public int charset() {
		return charset;
	}

	/**
	 * The national character set's id, which an {@code NVARCHAR2} goes in (#215), read from {@code connection} the
	 * first time, a round trip, once per physical connection where it was once per call; or -1 when it cannot be read.
	 * A database's, as {@link #charset}.
	 */
	public int nationalCharset(Connection connection) {
		int known = nationalCharset;
		if (known == UNREAD) {
			known = io.github.rponte.penitent.internal.convert.DatabaseCharset.readNational(connection);
			if (known >= 0) {
				nationalCharset = known;
			}
		}
		return known;
	}

	private static Session read(Connection connection) {
		try {
			DatabaseMetaData metadata = connection.getMetaData();
			int database = metadata.getDatabaseMajorVersion();
			return new Session(new DriverProfile(metadata.getDriverMajorVersion(), database),
					OracleDialect.of(database), io.github.rponte.penitent.internal.convert.DatabaseCharset.of(connection));
		} catch (SQLException e) {
			throw new SqlFailure(null, e, PlsqlFailure.Phase.PREPARATION);
		}
	}

	/**
	 * The driver's own connection behind {@code connection}: behind the library's boundary and a pool's wrapper, the
	 * same on every lease of one physical connection. A connection that unwraps to none, as a test's fake, is its own.
	 */
	private static Object physicalOf(Connection connection) {
		Connection real = DriverBoundary.real(connection);
		try {
			OracleConnection oracle = real.unwrap(OracleConnection.class);
			return oracle == null ? real : DriverBoundary.real(oracle);
		} catch (SQLException | RuntimeException e) {
			return real;
		}
	}

	@Override
	public String toString() {
		return "driver " + driver.driver() + ", " + dialect;
	}
}
