package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/** The edition of a test: created by begin, dropped by end, and nothing left behind; and the prerequisites. */
class PlsqlMocksLifecycleTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	private static DataSource pool;
	private static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
	}

	private static int count(DataSource dataSource, String sql) {
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getInt(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("tests in a row each get an edition, and after end the routine is real and no edition is left")
	void tests_in_a_row() {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		for (String stubbed : new String[] { "24.90", "31.00" }) {
			try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
				mocks.begin();
				when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal(stubbed));

				assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo(stubbed);
			}
			assertThat(freights.calculate("SP", "CE")).as("real after end").isEqualByComparingTo("75");
		}
		assertThat(count(pool, "SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'"))
				.isZero();
		assertThat(count(pool, "SELECT COUNT(*) FROM PENITENT_MOCK_CALLS")).as("calls of ended tests").isZero();
	}

	@Test
	@DisplayName("a connection taken from the pool after end runs in the database's default edition")
	void connection_after_end() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			assertThat(count(dataSource, "SELECT COUNT(*) FROM DUAL WHERE SYS_CONTEXT('USERENV', 'CURRENT_EDITION_NAME')"
					+ " LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'")).isEqualTo(1);
		}
		assertThat(count(dataSource, "SELECT COUNT(*) FROM DUAL WHERE SYS_CONTEXT('USERENV', 'CURRENT_EDITION_NAME')"
				+ " = 'ORA$BASE'")).isEqualTo(1);
	}

	@Test
	@DisplayName("a connection taken before begin, and kept, stays outside the edition and sees the real routine")
	void connection_taken_before_begin() throws SQLException {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (Connection before = dataSource.getConnection(); PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

			assertThat(PlsqlPackages.using(freights, before).calculate("SP", "CE")).isEqualByComparingTo("75");
			assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
		}
	}

	@Test
	@DisplayName("a connection taken in the test and still open at end keeps the edition in use: end fails, saying so")
	void connection_open_at_end() throws SQLException {
		PlsqlMocks mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		Connection open = dataSource.getConnection();
		try {
			assertThatThrownBy(mocks::end)
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("still be open");
		} finally {
			open.close();
		}
		// the edition left behind is dropped by the next begin
		try (PlsqlMocks next = PlsqlMocks.on(dataSource)) {
			next.begin();
		}
		assertThat(count(pool, "SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'"))
				.isZero();
	}

	@Test
	@DisplayName("an edition gone before end, as in #480: end fails, saying what ALL_EDITIONS then held, and not blaming"
			+ " an open connection")
	void edition_gone_at_end() throws SQLException {
		PlsqlMocks mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		String edition;
		try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT EDITION_NAME FROM ALL_EDITIONS"
						+ " WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'")) {
			result.next();
			edition = result.getString(1);
		}
		TestDatabase.execute(pool, "DROP EDITION " + edition + " CASCADE");

		assertThatThrownBy(mocks::end)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("ORA-38802")
				.hasMessageContaining("ALL_EDITIONS then had no row for " + edition)
				.hasMessageContaining("no other edition of the mocks")
				.hasMessageNotContaining("still be open");
	}

	@Test
	@DisplayName("the database's log of the editions' DDL, which the tests keep for #480, tells an edition dropped by"
			+ " another session from one that Penitent's own session dropped twice")
	void edition_log_tells_who_dropped() {
		assumeTrue(TestDatabase.oracle().logsEditions(), "the edition log could not be installed on this database");
		PlsqlMocks mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		String edition = mockEdition();
		TestDatabase.oracle().executeAsAdmin("DROP EDITION " + edition + " CASCADE");
		assertThatThrownBy(mocks::end).hasMessageContaining("ORA-38802");

		List<OracleUnderTest.EditionEvent> log = TestDatabase.oracle().editionLog(edition);

		assertThat(log).extracting(OracleUnderTest.EditionEvent::step).containsExactly(
				"BEFORE CREATE", "AFTER CREATE", "BEFORE DROP", "AFTER DROP", "BEFORE DROP", "ERROR 38802");
		// the administrator's drop, done, then Penitent's, failed: two sessions, not one that dropped twice
		assertThat(log.get(3).user()).isEqualToIgnoringCase(TestDatabase.oracle().adminUser());
		assertThat(log.get(4).user()).isEqualToIgnoringCase(OracleUnderTest.USER);
		assertThat(log.get(4).sid()).isEqualTo(log.get(5).sid());
		assertThat(log.get(4).statement()).contains("DROP EDITION " + edition + " CASCADE");
	}

	private static String mockEdition() {
		try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT EDITION_NAME FROM ALL_EDITIONS"
						+ " WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'")) {
			result.next();
			return result.getString(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	@DisplayName("a pool with no connection to spare: the stub fails saying the mocks need one of their own")
	void pool_with_no_connection_to_spare() throws SQLException {
		com.zaxxer.hikari.HikariDataSource single = TestDatabase.newPool(OracleUnderTest.USER);
		single.setMaximumPoolSize(1);
		single.setConnectionTimeout(1000);
		DataSource wrapped = PlsqlMocks.wrap(single);
		try (PlsqlMocks mocks = PlsqlMocks.on(wrapped)) {
			mocks.begin();
			Freights mock = mocks.mock(Freights.class);
			try (Connection held = wrapped.getConnection()) {   // as a test transaction holds it
				assertThatThrownBy(() -> when(mock.calculate("SP", "CE")).thenReturn(BigDecimal.ONE))
						.isInstanceOf(IllegalStateException.class)
						.hasMessageContaining("connection of their own")
						.hasMessageContaining("pool");
			}
		} finally {
			single.close();
		}
	}

	@Test
	@DisplayName("a stub added after the package was used: the next call in a session that kept the package fails"
			+ " once with ORA-04068, as a recompilation does, and the call after it sees the stub")
	void stub_after_the_package_was_used() throws SQLException {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			try (Connection session = dataSource.getConnection()) {   // after begin: in the edition
				Freights mock = mocks.mock(Freights.class);
				when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));
				Freights inSession = PlsqlPackages.using(freights, session);
				assertThat(inSession.calculate("SP", "CE")).isEqualByComparingTo("24.90");

				when(mock.calculate("RJ", "BA")).thenReturn(new BigDecimal("31"));

				assertThatThrownBy(() -> inSession.calculate("RJ", "BA")).hasMessageContaining("ORA-04068");
				assertThat(inSession.calculate("RJ", "BA")).isEqualByComparingTo("31");
			}
		}
	}

	@Test
	@DisplayName("an edition left by a run that died is dropped by the next begin")
	void leftover_edition() {
		TestDatabase.execute(pool, "CREATE EDITION PENITENT_MOCK_LEFTOVER AS CHILD OF ORA$BASE");

		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
		}

		assertThat(count(pool, "SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME = 'PENITENT_MOCK_LEFTOVER'"))
				.isZero();
	}

	@Test
	@DisplayName("mocks that begin on another pool of the same database, while others are on, are refused, and the"
			+ " edition in use is left alone")
	void second_mocks_on_the_same_database() {
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		com.zaxxer.hikari.HikariDataSource otherPool = TestDatabase.newPool(OracleUnderTest.USER);
		try (PlsqlMocks first = PlsqlMocks.on(dataSource)) {
			first.begin();
			when(first.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

			PlsqlMocks second = PlsqlMocks.on(PlsqlMocks.wrap(otherPool));
			assertThatThrownBy(second::begin)
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("have not ended")
					.hasMessageContaining("one at a time");

			assertThat(freights.calculate("SP", "CE")).as("the first edition, still in use").isEqualByComparingTo("24.90");
		} finally {
			otherPool.close();
		}
		assertThat(count(pool, "SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'"))
				.isZero();
	}

	@Test
	@DisplayName("a call on a mock that is neither stubbed nor verified fails at the next call on a mock, saying why")
	void unused_call_then_another_call() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			Freights mock = mocks.mock(Freights.class);
			mock.calculate("RJ", "BA");

			assertThatThrownBy(() -> when(mock.calculate("SP", "CE")).thenReturn(BigDecimal.ONE))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("Freights.calculate('RJ', 'BA')")
					.hasMessageContaining("neither stubbed nor verified")
					.hasMessageContaining("the code under test");
		}
	}

	@Test
	@DisplayName("a call on a mock that is neither stubbed nor verified, as the last thing of a test, fails at end,"
			+ " which still drops the edition")
	void unused_call_at_end() {
		PlsqlMocks mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("42.99"));
		mock.calculate("SP", "CE");

		assertThatThrownBy(mocks::end)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("Freights.calculate('SP', 'CE')")
				.hasMessageContaining("neither stubbed nor verified");
		assertThat(count(pool, "SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'"))
				.isZero();
	}

	@Test
	@DisplayName("begin twice without end is refused")
	void begin_twice() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			assertThatThrownBy(mocks::begin).isInstanceOf(IllegalStateException.class).hasMessageContaining("already");
		}
	}

	@Test
	@DisplayName("wrap gives the same DataSource for the same pool, so the application and the mocks cannot get apart")
	void wrap_once_per_pool() {
		DataSource again = PlsqlMocks.wrap(pool);

		assertThat(again).isSameAs(dataSource);
		assertThat(PlsqlMocks.wrap(dataSource)).as("wrapping a wrapped one").isSameAs(dataSource);
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);
		try (PlsqlMocks mocks = PlsqlMocks.on(again)) {
			mocks.begin();
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

			assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
		}
	}

	@Test
	@DisplayName("a DataSource that is not wrapped is refused, since its connections would never enter the edition")
	void not_wrapped() {
		assertThatThrownBy(() -> PlsqlMocks.on(pool))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("PlsqlMocks.wrap");
	}

	@Test
	@DisplayName("prepare again, on a schema already prepared, is harmless")
	void prepare_again() {
		PlsqlMocks.prepare(TestDatabase.adminPool(), pool, OracleUnderTest.USER);

		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
		}
	}

	@Test
	@DisplayName("a schema without the prerequisites is refused at begin, naming what is missing and the scripts")
	void missing_prerequisites() {
		TestDatabase.execute(TestDatabase.adminPool(),
				"CREATE USER PENITENT_IT_MOCKS_UNPREPARED IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\"",
				"GRANT CREATE SESSION TO PENITENT_IT_MOCKS_UNPREPARED");
		try (com.zaxxer.hikari.HikariDataSource unpreparedPool = TestDatabase.newPool("PENITENT_IT_MOCKS_UNPREPARED")) {
			DataSource unprepared = PlsqlMocks.wrap(unpreparedPool);

			assertThatThrownBy(() -> PlsqlMocks.on(unprepared).begin())
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("editions are not enabled for PENITENT_IT_MOCKS_UNPREPARED")
					.hasMessageContaining("CREATE ANY EDITION")
					.hasMessageContaining("PENITENT_MOCK")
					.hasMessageContaining("penitent-mock-admin.sql")
					.hasMessageContaining("penitent-mock-schema.sql");
		}
	}
}
