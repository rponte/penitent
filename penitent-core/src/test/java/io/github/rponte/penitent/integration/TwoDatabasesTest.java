package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Logger;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.zaxxer.hikari.HikariDataSource;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * One application calling two Oracle databases of different versions in the same JVM, with one driver (#440): the
 * tests' Oracle 12.2 and a second database, Oracle AI Database 26ai, which this class starts. Each proxy has its own
 * pool, and each call takes the path of its own database: a table's {@code %ROWTYPE} found by its shape on 12.2 and by
 * its name on 26ai, a {@code BOOLEAN} that comes back through a block with driver 23 on 12.2 and directly on 26ai. It
 * runs where the tests' database is 12.2, so that only one database is emulated on a developer's machine.
 */
class TwoDatabasesTest extends OracleIntegrationTest {

	/** The second database, 26ai by default, as the tests' default image. */
	private static final String SECOND_IMAGE = System.getProperty("penitent.second.database.image",
			"gvenzl/oracle-free:23.26.4-slim-faststart");

	/** TWO_DB_ITEM_T, and TWO_DB_ITEMS%ROWTYPE. */
	record Item(Long id, String name) {
	}

	@PlsqlPackage("TWO_DB_PKG")
	interface TwoDb {
		int version();

		Item echoItem(Item p);

		Item itemRow(long pId);

		String nameOf(Item p);

		List<Item> items();

		Boolean negate(Boolean p);

		@PlsqlBlock("begin :result := not :value; end;")
		Boolean blockNegate(Boolean value);
	}

	private static OracleUnderTest second;

	private static HikariDataSource legacy;

	private static HikariDataSource current;

	@BeforeAll
	static void startTheSecondDatabase() {
		assumeTrue(DATABASE_MAJOR_VERSION == 12, "runs where the tests' database is 12.2, beside a second one");
		second = OracleUnderTest.start(SECOND_IMAGE);
		legacy = newPool();
		current = new HikariDataSource();
		current.setJdbcUrl(second.jdbcUrl());
		current.setUsername(OracleUnderTest.USER);
		current.setPassword(OracleUnderTest.PASSWORD);
		current.setMaximumPoolSize(5);
		current.setInitializationFailTimeout(java.time.Duration.ofSeconds(30).toMillis());
		for (DataSource dataSource : List.of(legacy, current)) {
			Flyway.configure()
					.dataSource(dataSource)
					.locations("classpath:db/two-databases")
					.table("two_databases_history")
					.baselineOnMigrate(true)
					.baselineVersion("0")
					.placeholderReplacement(false)
					.load()
					.migrate();
		}
	}

	@AfterAll
	static void closePools() {
		if (legacy != null) {
			legacy.close();
		}
		if (current != null) {
			current.close();
		}
	}

	@Test
	@DisplayName("a proxy per database, called alternately: each call takes its own database's path")
	void a_proxy_per_database() {
		TwoDb onLegacy = PlsqlPackages.create(TwoDb.class, legacy);
		TwoDb onCurrent = PlsqlPackages.create(TwoDb.class, current);

		for (int round = 0; round < 2; round++) {
			for (TwoDb db : List.of(onCurrent, onLegacy)) {
				assertThat(db.echoItem(new Item(7L, "seven"))).isEqualTo(new Item(7L, "seven"));
				assertThat(db.itemRow(2)).isEqualTo(new Item(2L, "two"));
				assertThat(db.nameOf(new Item(3L, "three"))).isEqualTo("3:three");
				assertThat(db.items()).containsExactly(new Item(1L, "one"), new Item(2L, "two"));
				assertThat(db.negate(true)).isFalse();
				assertThat(db.negate(null)).isNull();
			}
		}
		assertThat(onLegacy.version()).isEqualTo(12);
		assertThat(onCurrent.version()).isEqualTo(23);
	}

	@Test
	@DisplayName("a block's null BOOLEAN that driver 23 misreads warns for the older database, though the newer one"
			+ " called the method first")
	void warns_for_the_older_database() {
		TwoDb onLegacy = PlsqlPackages.create(TwoDb.class, legacy);
		TwoDb onCurrent = PlsqlPackages.create(TwoDb.class, current);

		List<String> warnings = warnings(() -> {
			onCurrent.blockNegate(true);
			onLegacy.blockNegate(true);
			onLegacy.blockNegate(true);
		});

		if (nullBooleanOutputMisread()) {
			assertThat(warnings).hasSize(1).allSatisfy(w -> assertThat(w).contains("blockNegate"));
		} else {
			assertThat(warnings).isEmpty();
		}
	}

	@Test
	@DisplayName("one proxy whose DataSource routes each call to either database, the same schema on both: described on"
			+ " one, it serves the other, whichever comes first")
	void one_proxy_routed() {
		for (boolean currentFirst : List.of(true, false)) {
			Routing routing = new Routing();
			TwoDb routed = PlsqlPackages.create(TwoDb.class, routing);
			for (DataSource target : currentFirst ? List.of(current, legacy) : List.of(legacy, current)) {
				routing.target = target;
				assertThat(routed.version()).isEqualTo(target == current ? 23 : 12);
				assertThat(routed.echoItem(new Item(7L, "seven"))).isEqualTo(new Item(7L, "seven"));
				assertThat(routed.itemRow(2)).isEqualTo(new Item(2L, "two"));
				assertThat(routed.nameOf(new Item(3L, "three"))).isEqualTo("3:three");
				assertThat(routed.items()).containsExactly(new Item(1L, "one"), new Item(2L, "two"));
				assertThat(routed.negate(null)).isNull();
			}
		}
	}

	private static List<String> warnings(Runnable call) {
		ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory
				.getLogger("io.github.rponte.penitent.call");
		ListAppender<ILoggingEvent> events = new ListAppender<>();
		events.start();
		logger.addAppender(events);
		try {
			call.run();
		} finally {
			logger.detachAppender(events);
		}
		return events.list.stream()
				.filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN)
				.map(ILoggingEvent::getFormattedMessage)
				.toList();
	}

	/** A DataSource that hands out the connections of whichever database {@link #target} names, as a router does. */
	private static final class Routing implements DataSource {

		volatile DataSource target;

		@Override
		public Connection getConnection() throws SQLException {
			return target.getConnection();
		}

		@Override
		public Connection getConnection(String username, String password) throws SQLException {
			return target.getConnection(username, password);
		}

		@Override
		public PrintWriter getLogWriter() {
			return null;
		}

		@Override
		public void setLogWriter(PrintWriter out) {
		}

		@Override
		public void setLoginTimeout(int seconds) {
		}

		@Override
		public int getLoginTimeout() {
			return 0;
		}

		@Override
		public Logger getParentLogger() {
			return Logger.getGlobal();
		}

		@Override
		public <T> T unwrap(Class<T> iface) throws SQLException {
			throw new SQLException("not a wrapper");
		}

		@Override
		public boolean isWrapperFor(Class<?> iface) {
			return false;
		}
	}
}
