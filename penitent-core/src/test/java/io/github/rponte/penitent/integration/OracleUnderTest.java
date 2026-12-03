package io.github.rponte.penitent.integration;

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
 * Oracle 21c, through the Testcontainers module, which creates the user;
 * <li>{@code ghcr.io/oracle/adb-free}, Oracle's Autonomous Database Free, as {@code ghcr.io/oracle/adb-free:26.11.3.1}
 * for Oracle 19c, the only 19c image that Oracle publishes without a login: a versioned tag, since {@code latest}
 * moves to each new build (#269). It has no user but {@code ADMIN}, so this class
 * creates {@value #USER} with the grants that gvenzl's Oracle XE gives it.
 * </ul>
 *
 * <p>Every image is reached the same way: plain TCP, a service name, an administrator for what a regular user
 * cannot do, and the default tablespace read from the database, {@code USERS} or, on the Autonomous Database,
 * {@code DATA}.
 *
 * <p>Each module's tests start their own container, in a JVM of their own. With {@code TESTCONTAINERS_REUSE_ENABLE}
 * on, as the CI has it (#294), Testcontainers gives the next module the container the previous one started, instead
 * of a new one, which on the Autonomous Database takes a minute and a half: this class then drops what the previous
 * module's tests left, as {@link #prepare()} says, so that each module still starts from a database as a new container
 * has it. Without it, as on a developer's machine by default, each module has a new container, as before.
 */
abstract class OracleUnderTest {

	static final String USER = "plsql_test";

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

	abstract GenericContainer<?> container();

	/**
	 * Where a new container writes down the users it has before any test runs, but {@value #USER}: the image's own,
	 * which a reused container keeps.
	 */
	private static final String USERS_BEFORE_THE_TESTS = "/tmp/penitent-users-before-the-tests";

	/**
	 * Leaves the database with {@value #USER}, with the grants of gvenzl's Oracle XE, and nothing else of the tests. A
	 * new container's users are written down in it; a reused one has what the tests of a previous module left: the
	 * editions under {@code ORA$BASE}, which the mocks' tests create, the users that are not written down, and the
	 * public synonyms for their objects. Those are dropped, and {@value #USER} created again.
	 */
	private void prepare() {
		List<String> before = usersBeforeTheTests();
		if (before == null) {
			List<String> users = users();
			// gvenzl's image creates it; the Autonomous Database has no user but its own
			boolean created = users.remove(USER.toUpperCase());
			writeUsersBeforeTheTests(users);
			if (!created) {
				createTestUser();
			}
			return;
		}
		List<String> left = users();
		left.removeAll(before);
		for (String edition : queryAsAdmin("SELECT edition_name FROM dba_editions WHERE edition_name <> 'ORA$BASE'"
				+ " START WITH edition_name = 'ORA$BASE' CONNECT BY PRIOR edition_name = parent_edition_name"
				+ " ORDER BY LEVEL DESC")) {
			executeAsAdmin("DROP EDITION \"" + edition + "\" CASCADE");
		}
		for (String user : left) {
			for (String synonym : queryAsAdmin("SELECT synonym_name FROM dba_synonyms WHERE owner = 'PUBLIC'"
					+ " AND table_owner = '" + user + "'")) {
				executeAsAdmin("DROP PUBLIC SYNONYM \"" + synonym + "\"");
			}
			executeAsAdmin("DROP USER \"" + user + "\" CASCADE");
		}
		createTestUser();
	}

	/** The users that are not Oracle's own. */
	private List<String> users() {
		return queryAsAdmin("SELECT username FROM dba_users WHERE oracle_maintained = 'N'");
	}

	private void createTestUser() {
		executeAsAdmin(
				"CREATE USER " + USER + " IDENTIFIED BY \"" + PASSWORD + "\" QUOTA UNLIMITED ON " + defaultTablespace(),
				"GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE MATERIALIZED VIEW, CREATE SYNONYM TO " + USER);
	}

	/** The users written down in the container, or {@code null} in a new container, which has not written them yet. */
	private List<String> usersBeforeTheTests() {
		var result = exec("cat", USERS_BEFORE_THE_TESTS);
		if (result.getExitCode() != 0) {
			return null;
		}
		return result.getStdout().lines().filter(line -> !line.isBlank()).toList();
	}

	private void writeUsersBeforeTheTests(List<String> users) {
		List<String> command = new ArrayList<>(List.of("sh", "-c", "printf '%s\\n' \"$@\" > " + USERS_BEFORE_THE_TESTS, "sh"));
		command.addAll(users);
		var result = exec(command.toArray(String[]::new));
		if (result.getExitCode() != 0) {
			throw new IllegalStateException("failed to write down the users of the test database: " + result.getStderr());
		}
	}

	private org.testcontainers.containers.Container.ExecResult exec(String... command) {
		try {
			return container().execInContainer(command);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("interrupted while preparing the test database", e);
		}
	}

	private List<String> queryAsAdmin(String query) {
		try (Connection connection = admin();
				Statement statement = connection.createStatement();
				var result = statement.executeQuery(query)) {
			List<String> values = new ArrayList<>();
			while (result.next()) {
				values.add(result.getString(1));
			}
			return values;
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the test database: " + query, e);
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

	/** A connection as the database's administrator, which reads what the test user may not, such as v$sesstat. */
	Connection adminConnection() throws SQLException {
		return admin();
	}

	private Connection admin() throws SQLException {
		return DriverManager.getConnection(jdbcUrl(), adminUser(), PASSWORD);
	}

	private static final class Gvenzl extends OracleUnderTest {

		private final OracleContainer container;

		Gvenzl(String image) {
			container = new OracleContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("gvenzl/oracle-free")) {
				// the Testcontainers module is for Oracle Free, whose database is FREEPDB1; Oracle XE, as 21c, calls it XEPDB1
				@Override
				public String getDatabaseName() {
					return image.contains("oracle-xe") ? "XEPDB1" : super.getDatabaseName();
				}
			}
					.withUsername(USER)
					.withPassword(PASSWORD)
					.withReuse(true);
		}

		@Override
		GenericContainer<?> container() {
			return container;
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
	 * Oracle's Autonomous Database Free. Its listener takes plain TCP on 1521, besides TLS on 1522, which its
	 * documentation is about: no wallet is needed. It mounts a file system of its own, hence {@code SYS_ADMIN} and
	 * {@code /dev/fuse}, and it reports itself ready through the container's health check. The image is for
	 * {@code linux/amd64} only; on an ARM machine, Docker runs it emulated.
	 */
	private static final class Autonomous extends OracleUnderTest {

		private static final int PORT = 1521;
		private static final String SERVICE = "myatp_tp.adb.oraclecloud.com";

		private final GenericContainer<?> container;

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
		GenericContainer<?> container() {
			return container;
		}

		@Override
		void startContainer() {
			container.start();
			awaitAdminPassword();
		}

		/**
		 * The health check turns healthy before the container sets {@code ADMIN}'s password, which until then
		 * refuses the login with ORA-01017: the login is retried for a while.
		 */
		private void awaitAdminPassword() {
			long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
			while (true) {
				try (Connection connection = DriverManager.getConnection(jdbcUrl(), adminUser(), PASSWORD)) {
					return;
				} catch (SQLException e) {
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

		@Override
		String jdbcUrl() {
			return "jdbc:oracle:thin:@//" + container.getHost() + ":" + container.getMappedPort(PORT) + "/" + SERVICE;
		}

		@Override
		String adminUser() {
			return "admin";
		}
	}
}
