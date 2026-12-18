package io.github.rponte.penitent.mock;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;

import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.Device;

/**
 * The Oracle the tests run against, in a container, with the user {@value #USER}: Oracle 23ai by default,
 * or another image given by the {@code oracle.database.image} property.
 *
 * <ul>
 * <li>{@code gvenzl/oracle-free} and {@code gvenzl/oracle-xe}, as {@code gvenzl/oracle-xe:21-slim-faststart} for
 * Oracle 21c, through the Testcontainers module;
 * <li>{@code ghcr.io/oracle/adb-free}, Oracle's Autonomous Database Free, as {@code ghcr.io/oracle/adb-free:26.11.3.1}
 * for Oracle 19c, the only 19c image that Oracle publishes without a login: a versioned tag, since {@code latest}
 * moves to each new build (#269); and as {@code ghcr.io/oracle/adb-free:26.11.3.1-26ai} for Oracle AI Database
 * 26ai on the Autonomous Database (#265). It has no user but {@code ADMIN} and its own.
 * <li>{@code ghcr.io/rponte/penitent-oracle}, Oracle 12c Release 2 (12.2.0.1) Enterprise Edition built for
 * Penitent's tests from the binaries of Oracle's own image of 2017 ({@code docker/oracle-12.2}), in two character
 * sets: {@code ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-al32utf8-slim-20261213} and
 * {@code ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-we8dec-slim-20261213}. A container database whose pluggable
 * database is {@code ORCLPDB1}, reached as gvenzl's images are, since it follows their contract: the passwords and
 * the user from the environment, and the same line in the log when it is ready.
 * </ul>
 *
 * <p>On 12.2, the two character sets prove different things, and neither replaces the other: {@code AL32UTF8} any
 * text, as {@code U+2028}, CJK or an emoji; {@code WE8DEC}, the narrowest single-byte set (#396), what the library
 * does in a character set that is not Unicode, as many 12.2 databases have one. The first is for every day; both run
 * in the CI of a pull request while 12.2's support is under way (#256).
 *
 * <p>On any of them, this class creates {@value #USER}, with the grants that gvenzl's Oracle XE gives it.
 *
 * <p>A copy of penitent-core's {@code OracleUnderTest}: a test class cannot be shared between modules without
 * publishing a test jar.
 *
 * <p>Every image is reached the same way: a service name, an administrator for what a regular user cannot do, and
 * the default tablespace read from the database, {@code USERS} or, on the Autonomous Database, {@code DATA}. gvenzl's
 * images over plain TCP; the Autonomous Database over TLS, as the cloud only accepts it.
 *
 * <p>Each module's tests start their own container, in a JVM of their own. With {@code TESTCONTAINERS_REUSE_ENABLE}
 * on, as the CI has it (#294), Testcontainers gives the next module the container the previous one started, instead
 * of a new one, which on the Autonomous Database takes a minute and a half: this class then drops what the previous
 * module's tests left, as {@code prepare()} says, so that each module still starts from a database as a new container
 * has it. Without it, as on a developer's machine by default, each module has a new container, as before.
 */
abstract class OracleUnderTest {

	static final String USER = "penitent_it_mocks";

	/** Long, mixed and without a user's name, as the Autonomous Database requires of every password. */
	static final String PASSWORD = "Penitent_Test_2026";

	abstract String jdbcUrl();

	abstract String adminUser();

	static OracleUnderTest start(String image) {
		OracleUnderTest oracle = image.contains("adb-free") ? new Autonomous(image) : new Gvenzl(image);
		oracle.startContainer();
		oracle.prepare();
		return oracle;
	}

	abstract void startContainer();

	/**
	 * Leaves the database with {@value #USER}, with the grants of gvenzl's Oracle XE, and nothing else of the tests,
	 * which a reused container has from a previous module. The users the tests create are named
	 * {@code PENITENT_IT_<MODULE>[_<ROLE>]}, as {@value #USER} is (#299), but the dictionary report's, {@code ERP_APP},
	 * {@code ERP_OTHER} and {@code APP_USER}; an image's own users are not, and the Autonomous Database creates some of
	 * them after it is healthy, such as ORDS's, still connected. Those users are dropped, with their public synonyms,
	 * and the editions under {@code ORA$BASE}, which the mocks' tests create; then {@value #USER} is created again, also
	 * on a new gvenzl container, whose image created it with the same grants.
	 */
	private void prepare() {
		// one connection for all of it: one per statement made a burst the listener refused, with ORA-12516
		try (Connection connection = admin(); Statement statement = connection.createStatement()) {
			for (String edition : query(statement, "SELECT edition_name FROM dba_editions"
					+ " WHERE edition_name <> 'ORA$BASE' START WITH edition_name = 'ORA$BASE'"
					+ " CONNECT BY PRIOR edition_name = parent_edition_name ORDER BY LEVEL DESC")) {
				statement.execute("DROP EDITION \"" + edition + "\" CASCADE");
			}
			for (String user : query(statement, "SELECT username FROM dba_users WHERE oracle_maintained = 'N'"
					+ " AND (username LIKE 'PENITENT\\_IT\\_%' ESCAPE '\\'"
					+ " OR username IN ('ERP_APP', 'ERP_OTHER', 'APP_USER'))")) {
				for (String synonym : query(statement, "SELECT synonym_name FROM dba_synonyms WHERE owner = 'PUBLIC'"
						+ " AND table_owner = '" + user + "'")) {
					statement.execute("DROP PUBLIC SYNONYM \"" + synonym + "\"");
				}
				statement.execute("DROP USER \"" + user + "\" CASCADE");
			}
			String tablespace = query(statement, "SELECT property_value FROM database_properties"
					+ " WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'").get(0);
			statement.execute("CREATE USER " + USER + " IDENTIFIED BY \"" + PASSWORD + "\" QUOTA UNLIMITED ON " + tablespace);
			statement.execute("GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE MATERIALIZED VIEW, CREATE SYNONYM TO " + USER);
			installEditionLog(statement);
		} catch (SQLException e) {
			throw new IllegalStateException("failed to prepare the test database", e);
		}
	}

	/** One step of an edition's DDL in the database's log: who ran it, and how it ended. */
	record EditionEvent(java.sql.Timestamp at, String phase, String event, String user, long sid, String module,
			String statement) {
		String step() {
			return phase + " " + event;
		}
	}

	/** When this JVM began to read the log, in the database's time: a reused container has the previous modules' rows. */
	private java.sql.Timestamp logSince;

	boolean logsEditions() {
		return logSince != null;
	}

	/**
	 * Logs every CREATE and DROP of an edition, before and after it runs, and every ORA-38802, with the session that
	 * ran it, in a table of the administrator's, through triggers on the database; {@link EditionLogListener} prints,
	 * once the tests have run, the log of each edition that got ORA-38802, as #480 does now and then on 21c XE: whether another session dropped the
	 * edition first, or Penitent's own session ran the drop twice, or once and it failed after it had dropped. A
	 * database where the administrator cannot create the triggers, or one that refuses them, runs without the log.
	 */
	private void installEditionLog(Statement statement) {
		String insert = "INSERT INTO penitent_edition_log (at, phase, event, edition, user_name, sid, module, statement)"
				+ " VALUES (LOCALTIMESTAMP, %s, %s, %s, SYS_CONTEXT('USERENV', 'SESSION_USER'),"
				+ " SYS_CONTEXT('USERENV', 'SID'), SYS_CONTEXT('USERENV', 'MODULE'), l_text);";
		String body = """
				DECLARE
				    PRAGMA AUTONOMOUS_TRANSACTION;
				    l_pieces ora_name_list_t;
				    l_count PLS_INTEGER;
				    l_text VARCHAR2(4000);
				BEGIN
				    IF %s THEN
				        l_count := ora_sql_txt(l_pieces);
				        FOR i IN 1 .. NVL(l_count, 0) LOOP
				            l_text := SUBSTR(l_text || l_pieces(i), 1, 4000);
				        END LOOP;
				        l_text := RTRIM(l_text, CHR(0));
				        %s
				        COMMIT;
				    END IF;
				EXCEPTION
				    WHEN OTHERS THEN
				        ROLLBACK;
				END;""";
		try {
			statement.execute("""
					BEGIN
					    EXECUTE IMMEDIATE 'CREATE TABLE penitent_edition_log (id NUMBER GENERATED ALWAYS AS IDENTITY,
					        at TIMESTAMP, phase VARCHAR2(6), event VARCHAR2(30), edition VARCHAR2(128),
					        user_name VARCHAR2(128), sid NUMBER, module VARCHAR2(64), statement VARCHAR2(4000))';
					EXCEPTION
					    WHEN OTHERS THEN
					        IF SQLCODE <> -955 THEN
					            RAISE;
					        END IF;
					END;""");
			statement.execute("CREATE OR REPLACE TRIGGER penitent_edition_before BEFORE DDL ON DATABASE\n"
					+ body.formatted("ora_dict_obj_type = 'EDITION'",
							insert.formatted("'BEFORE'", "ora_sysevent", "ora_dict_obj_name")));
			statement.execute("CREATE OR REPLACE TRIGGER penitent_edition_after AFTER DDL ON DATABASE\n"
					+ body.formatted("ora_dict_obj_type = 'EDITION'",
							insert.formatted("'AFTER'", "ora_sysevent", "ora_dict_obj_name")));
			statement.execute("CREATE OR REPLACE TRIGGER penitent_edition_error AFTER SERVERERROR ON DATABASE\n"
					+ body.formatted("ora_is_servererror(38802)", insert.formatted("'ERROR'", "'38802'",
							// the edition the statement names, or else the one this session last began a DDL on
							"COALESCE(REGEXP_SUBSTR(UPPER(l_text), 'EDITION\\s+\"?([A-Z0-9_$#]+)', 1, 1, NULL, 1),"
									+ " (SELECT MAX(edition) KEEP (DENSE_RANK LAST ORDER BY id) FROM penitent_edition_log"
									+ " WHERE sid = SYS_CONTEXT('USERENV', 'SID') AND phase = 'BEFORE'))")));
			try (var result = statement.executeQuery("SELECT LOCALTIMESTAMP FROM DUAL")) {
				result.next();
				logSince = result.getTimestamp(1);
			}
		} catch (SQLException e) {
			System.err.println("[#480] the edition log could not be installed, and the tests run without it: "
					+ e.getMessage().strip());
		}
	}

	List<EditionEvent> editionLog(String edition) {
		return editionLog("edition = ?", edition);
	}

	/** The log since {@link #logSince}, in the order it was written, of the rows {@code where} takes. */
	private List<EditionEvent> editionLog(String where, Object... arguments) {
		try (Connection connection = admin(); var select = connection.prepareStatement(
				"SELECT at, phase, event, user_name, sid, module, statement FROM penitent_edition_log"
						+ " WHERE at >= ? AND " + where + " ORDER BY id")) {
			select.setTimestamp(1, logSince);
			for (int i = 0; i < arguments.length; i++) {
				select.setObject(i + 2, arguments[i]);
			}
			List<EditionEvent> events = new ArrayList<>();
			try (var result = select.executeQuery()) {
				while (result.next()) {
					events.add(new EditionEvent(result.getTimestamp(1), result.getString(2), result.getString(3),
							result.getString(4), result.getLong(5), result.getString(6), result.getString(7)));
				}
			}
			return events;
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the edition log", e);
		}
	}

	/**
	 * Prints the log of each edition that got ORA-38802 since this JVM began to read the log. The tests that drop an edition
	 * behind Penitent's back, on purpose, are among them, with the administrator's drop before Penitent's.
	 */
	void printEditionsGone() {
		if (!logsEditions()) {
			return;
		}
		try {
			List<EditionEvent> events = editionLog("edition IN (SELECT edition FROM penitent_edition_log"
					+ " WHERE phase = 'ERROR' AND at >= ?)", logSince);
			if (events.isEmpty()) {
				return;
			}
			System.err.println("[#480] the log of the editions that got ORA-38802 in this JVM, since " + logSince
					+ " (the tests that drop one on purpose are among them):");
			for (EditionEvent event : events) {
				System.err.println("[#480]   " + event);
			}
		} catch (RuntimeException e) {
			System.err.println("[#480] the edition log could not be read: " + e.getMessage());
		}
	}

	private static List<String> query(Statement statement, String query) throws SQLException {
		try (var result = statement.executeQuery(query)) {
			List<String> values = new ArrayList<>();
			while (result.next()) {
				values.add(result.getString(1));
			}
			return values;
		}
	}

	/** The tablespace a new user's tables go to, for its quota. */
	String defaultTablespace() {
		try (Connection connection = admin();
				Statement statement = connection.createStatement();
				var result = statement.executeQuery("SELECT property_value FROM database_properties"
						+ " WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'")) {
			result.next();
			return result.getString(1);
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the default tablespace of the test database", e);
		}
	}

	void executeAsAdmin(String... commands) {
		try (Connection connection = admin(); Statement statement = connection.createStatement()) {
			for (String command : commands) {
				statement.execute(command);
			}
		} catch (SQLException e) {
			throw new IllegalStateException("failed to prepare the test database", e);
		}
	}

	/**
	 * A connection as the administrator. For a few seconds after a burst of connections, such as a previous module's,
	 * the listener refuses new ones with ORA-12516, until the database tells it again how many it can take: it is
	 * tried again meanwhile.
	 */
	private Connection admin() throws SQLException {
		long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
		while (true) {
			try {
				return DriverManager.getConnection(jdbcUrl(), adminUser(), PASSWORD);
			} catch (SQLException e) {
				if (e.getErrorCode() != 12516 || System.nanoTime() > deadline) {
					throw e;
				}
			}
			try {
				Thread.sleep(1000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new SQLException("interrupted while waiting for the test database", e);
			}
		}
	}

	private static final class Gvenzl extends OracleUnderTest {

		private final OracleContainer container;

		Gvenzl(String image) {
			container = new OracleContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("gvenzl/oracle-free")) {
				// the Testcontainers module is for Oracle Free, whose database is FREEPDB1; Oracle XE, as 21c, calls it
				// XEPDB1, and Penitent's own 12.2 image ORCLPDB1
				@Override
				public String getDatabaseName() {
					return image.contains("oracle-xe") ? "XEPDB1"
							: image.contains("penitent-oracle") ? "ORCLPDB1" : super.getDatabaseName();
				}
			}
					// the image's own user, the same in every module: a different one would make each module's container
					// a different one, not reused (#294); prepare() creates the module's own user, USER
					.withUsername("penitent_it")
					.withPassword(PASSWORD)
					.withReuse(true);
		}

		@Override
		void startContainer() {
			// no stop: Testcontainers tears the container down when the JVM exits, unless it is reused
			container.start();
		}

		@Override
		String jdbcUrl() {
			return container.getJdbcUrl();
		}

		@Override
		String adminUser() {
			return "system";
		}
	}

	/**
	 * Oracle's Autonomous Database Free. It mounts a file system of its own, hence {@code SYS_ADMIN} and
	 * {@code /dev/fuse}, and it reports itself ready through the container's health check. The 19c image is for
	 * {@code linux/amd64} only, which Docker runs emulated on an ARM machine; the 26ai one is for {@code linux/arm64}
	 * too.
	 *
	 * <p>The tests connect over TLS, on 1522, as the cloud only accepts it, besides plain TCP on 1521, which the
	 * container takes too (#265). One-way TLS: the listener takes a client without a certificate, as the cloud does
	 * with an access list. The driver trusts the certificate of the wallet the container generates, through its
	 * {@code truststore.jks}, and checks the name in it, the container's host name, which is not the host it
	 * connects to: through {@code ssl_server_cert_dn}, as drivers 19 and 21 check the host name even with
	 * {@code ssl_server_dn_match} off. All of it in the URL, so that every connection of the tests takes it, and no
	 * driver needs the wallet's jars, {@code oraclepki} and, before driver 23, {@code osdt_core} and
	 * {@code osdt_cert}, which {@code cwallet.sso} would.
	 */
	private static final class Autonomous extends OracleUnderTest {

		private static final int PORT = 1522;
		private static final String SERVICE = "myatp_tp.adb.oraclecloud.com";
		private static final String TRUSTSTORE = "/u01/app/oracle/wallets/tls_wallet/truststore.jks";

		private final GenericContainer<?> container;

		/** The wallet's truststore, copied out of the container once it has generated it. */
		private Path truststore;

		@SuppressWarnings("resource") // no stop: Testcontainers tears the container down when the JVM exits, unless it is reused
		Autonomous(String image) {
			container = new GenericContainer<>(DockerImageName.parse(image))
					.withEnv("WORKLOAD_TYPE", "ATP")
					.withEnv("ADMIN_PASSWORD", PASSWORD)
					.withEnv("WALLET_PASSWORD", PASSWORD)
					.withEnv("ENABLE_ARCHIVE_LOG", "False")
					.withCreateContainerCmdModifier(command -> command.getHostConfig()
							.withCapAdd(Capability.SYS_ADMIN)
							.withDevices(Device.parse("/dev/fuse")))
					.withExposedPorts(PORT)
					.waitingFor(Wait.forHealthcheck().withStartupTimeout(Duration.ofMinutes(10)))
					.withReuse(true);
		}

		@Override
		void startContainer() {
			container.start();
			awaitAdminPassword();
		}

		/**
		 * The health check turns healthy before the container sets {@code ADMIN}'s password, which until then
		 * refuses the login with ORA-01017, and may turn it before the wallet is there: both are retried for a while.
		 */
		private void awaitAdminPassword() {
			long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
			while (true) {
				try {
					copyTruststore();
					try (Connection connection = DriverManager.getConnection(jdbcUrl(), adminUser(), PASSWORD)) {
						return;
					}
				} catch (SQLException | RuntimeException e) {
					if (System.nanoTime() > deadline) {
						throw new IllegalStateException("the test database did not accept the administrator's login", e);
					}
				}
				try {
					Thread.sleep(2000);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("interrupted while waiting for the test database", e);
				}
			}
		}

		private void copyTruststore() {
			if (truststore != null) {
				return;
			}
			try {
				Path copy = Files.createTempFile("penitent-adb-truststore", ".jks");
				copy.toFile().deleteOnExit();
				container.copyFileFromContainer(TRUSTSTORE, copy.toString());
				truststore = copy;
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		/**
		 * EZConnect Plus, which drivers 19, 21 and 23 read alike: the TLS settings as parameters of the URL, the
		 * certificate's name quoted, as it has an equals sign.
		 */
		@Override
		String jdbcUrl() {
			return "jdbc:oracle:thin:@tcps://" + container.getHost() + ":" + container.getMappedPort(PORT) + "/" + SERVICE
					+ "?ssl_server_cert_dn=\"CN=" + container.getContainerInfo().getConfig().getHostName() + "\""
					+ "&javax.net.ssl.trustStore=" + truststore
					+ "&javax.net.ssl.trustStorePassword=" + PASSWORD
					+ "&javax.net.ssl.trustStoreType=JKS";
		}

		@Override
		String adminUser() {
			return "admin";
		}
	}
}
