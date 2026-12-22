package io.github.rponte.penitent.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.spring.twodatabases.TwoDbItem;
import io.github.rponte.penitent.spring.twodatabases.current.CurrentItems;
import io.github.rponte.penitent.spring.twodatabases.legacy.LegacyItems;

/**
 * An application of two Oracle databases of different versions in Spring (#440): two {@code DataSource} beans, the
 * tests' Oracle 12.2 and a second database, Oracle AI Database 26ai, which this class starts; and two
 * {@code @EnablePlsqlPackages}, each naming its own, with {@code validateOnStartup} on. Each set of interfaces reaches
 * its own database, and joins the transaction of its own {@code DataSource}'s manager. It runs where the tests'
 * database is 12.2, so that only one database is emulated on a developer's machine.
 */
class TwoDatabasesSpringTest {

	private static final String SECOND_IMAGE = System.getProperty("penitent.second.database.image",
			"gvenzl/oracle-free:23.26.4-slim-faststart");

	private static DataSource legacy;

	private static HikariDataSource current;

	@BeforeAll
	static void startTheSecondDatabase() throws SQLException {
		legacy = TestDatabase.dataSource();
		try (Connection connection = legacy.getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() == 12,
					"runs where the tests' database is 12.2, beside a second one");
		}
		OracleUnderTest second = OracleUnderTest.start(SECOND_IMAGE);
		current = new HikariDataSource();
		current.setJdbcUrl(second.jdbcUrl());
		current.setUsername(OracleUnderTest.USER);
		current.setPassword(OracleUnderTest.PASSWORD);
		current.setMaximumPoolSize(5);
		current.setInitializationFailTimeout(java.time.Duration.ofSeconds(30).toMillis());
		for (DataSource dataSource : new DataSource[] { legacy, current }) {
			createFixture(new JdbcTemplate(dataSource));
		}
	}

	@AfterAll
	static void closeThePool() {
		if (current != null) {
			current.close();
		}
	}

	private static void createFixture(JdbcTemplate jdbc) {
		jdbc.execute("CREATE TABLE TWO_DB_ITEMS (ID NUMBER(10) PRIMARY KEY, NAME VARCHAR2(30))");
		jdbc.execute("INSERT INTO TWO_DB_ITEMS (ID, NAME) VALUES (2, 'two')");
		jdbc.execute("""
				CREATE OR REPLACE PACKAGE TWO_DB_PKG AS
					FUNCTION version RETURN NUMBER;
					PROCEDURE insert_item(p_id NUMBER);
					FUNCTION count_items RETURN NUMBER;
					FUNCTION item_row(p_id NUMBER) RETURN TWO_DB_ITEMS%ROWTYPE;
					FUNCTION negate(p BOOLEAN) RETURN BOOLEAN;
				END;
				""");
		jdbc.execute("""
				CREATE OR REPLACE PACKAGE BODY TWO_DB_PKG AS
					FUNCTION version RETURN NUMBER IS BEGIN RETURN DBMS_DB_VERSION.VERSION; END;
					PROCEDURE insert_item(p_id NUMBER) IS BEGIN INSERT INTO TWO_DB_ITEMS (ID, NAME) VALUES (p_id, 'new'); END;
					FUNCTION count_items RETURN NUMBER IS l_total NUMBER;
					BEGIN SELECT COUNT(*) INTO l_total FROM TWO_DB_ITEMS; RETURN l_total; END;
					FUNCTION item_row(p_id NUMBER) RETURN TWO_DB_ITEMS%ROWTYPE IS r TWO_DB_ITEMS%ROWTYPE;
					BEGIN SELECT * INTO r FROM TWO_DB_ITEMS WHERE ID = p_id; RETURN r; END;
					FUNCTION negate(p BOOLEAN) RETURN BOOLEAN IS BEGIN RETURN NOT p; END;
				END;
				""");
	}

	@Configuration
	@Import({ LegacyConfig.class, CurrentConfig.class })
	static class TwoDatabasesConfig {

		@Bean
		DataSource legacy() {
			// without close(), which the context would call on the module's shared pool
			return new DelegatingDataSource(legacy);
		}

		@Bean
		DataSource current() {
			return new DelegatingDataSource(current);
		}

		@Bean
		DataSourceTransactionManager legacyTransactions() {
			return new DataSourceTransactionManager(legacy());
		}

		@Bean
		DataSourceTransactionManager currentTransactions() {
			return new DataSourceTransactionManager(current());
		}
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = LegacyItems.class, dataSource = "legacy", validateOnStartup = true)
	static class LegacyConfig {
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = CurrentItems.class, dataSource = "current", validateOnStartup = true)
	static class CurrentConfig {
	}

	@Test
	@DisplayName("two @EnablePlsqlPackages, each naming its DataSource: validated on startup, each set reaches its own"
			+ " database and takes its path")
	void each_set_its_database() {
		try (var context = new AnnotationConfigApplicationContext(TwoDatabasesConfig.class)) {
			LegacyItems onLegacy = context.getBean(LegacyItems.class);
			CurrentItems onCurrent = context.getBean(CurrentItems.class);

			assertThat(onLegacy.version()).isEqualTo(12);
			assertThat(onCurrent.version()).isEqualTo(23);
			assertThat(onLegacy.itemRow(2)).isEqualTo(new TwoDbItem(2L, "two"));
			assertThat(onCurrent.itemRow(2)).isEqualTo(new TwoDbItem(2L, "two"));
			assertThat(onLegacy.negate(null)).isNull();
			assertThat(onCurrent.negate(null)).isNull();
		}
	}

	@Test
	@DisplayName("each set joins the transaction of its own DataSource's manager, and the other database does not see it")
	void each_set_its_transaction() {
		try (var context = new AnnotationConfigApplicationContext(TwoDatabasesConfig.class)) {
			LegacyItems onLegacy = context.getBean(LegacyItems.class);
			CurrentItems onCurrent = context.getBean(CurrentItems.class);
			TransactionTemplate legacyTx = new TransactionTemplate(
					context.getBean("legacyTransactions", DataSourceTransactionManager.class));
			TransactionTemplate currentTx = new TransactionTemplate(
					context.getBean("currentTransactions", DataSourceTransactionManager.class));
			int legacyBefore = onLegacy.countItems();
			int currentBefore = onCurrent.countItems();

			legacyTx.executeWithoutResult(legacyStatus -> {
				onLegacy.insertItem(100);
				currentTx.executeWithoutResult(currentStatus -> {
					onCurrent.insertItem(200);
					assertThat(onCurrent.countItems()).isEqualTo(currentBefore + 1);
					currentStatus.setRollbackOnly();
				});
				// the routine's insert, uncommitted, seen through the same transaction's session
				assertThat(onLegacy.countItems()).isEqualTo(legacyBefore + 1);
				legacyStatus.setRollbackOnly();
			});

			assertThat(onLegacy.countItems()).as("rolled back with its manager's transaction").isEqualTo(legacyBefore);
			assertThat(onCurrent.countItems()).as("rolled back with its manager's transaction").isEqualTo(currentBefore);
		}
	}
}
