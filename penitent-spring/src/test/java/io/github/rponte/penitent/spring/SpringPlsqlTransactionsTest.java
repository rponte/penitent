package io.github.rponte.penitent.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * {@link SpringPlsqlTransactions}: the core's {@code PlsqlTransactions}, set up as the interfaces of
 * {@code penitent-spring} are, so that a block of an application moving to Spring's transactions fails as the
 * interfaces next to it do, and keeps every refusal of the core and of {@code penitent-spring}.
 */
class SpringPlsqlTransactionsTest {

	private static DataSource dataSource;
	private static JdbcTemplate jdbc;

	@PlsqlPackage("FIXTURE_SPRING")
	interface Fixture {
		int sessionId();

		void insertItem(int id);

		void raiseError();
	}

	@BeforeAll
	static void startDatabase() {
		dataSource = TestDatabase.dataSource();
		jdbc = new JdbcTemplate(dataSource);
	}

	@AfterEach
	void deleteRows() {
		jdbc.update("delete from fixture_spring_item where id between 5000 and 5099");
		jdbc.update("delete from fixture_spring_deferred where id between 5000 and 5099");
	}

	private final Fixture fixture = SpringPlsqlPackages.create(Fixture.class, dataSource);

	private static boolean exists(int id) {
		return jdbc.queryForObject("select count(*) from fixture_spring_item where id = ?", Integer.class, id) > 0;
	}

	/** A row that breaks a constraint checked only at the commit, so that the commit fails. */
	private static void breakAtCommit(Connection connection, int id) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.executeUpdate("insert into fixture_spring_deferred values (" + id + ", -1)");
		}
	}

	// ── the translator ────────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("a commit that fails arrives as Spring's DataAccessException, as from the interfaces")
	void commit_fails_as_data_access_exception() {
		PlsqlTransactions transactions = SpringPlsqlTransactions.of(dataSource);

		assertThatThrownBy(() -> transactions.run(tx -> {
			tx.using(fixture).insertItem(5000);
			breakAtCommit(tx.connection(), 5000);
		}))
				.as("the driver reports ORA-02091 as a SQLTransactionRollbackException, which Spring translates so")
				.isInstanceOf(PessimisticLockingFailureException.class)
				.hasMessageContaining("ORA-02091")
				.hasMessageContaining("FIXTURE_SPRING_POSITIVE");

		assertThat(exists(5000)).as("rolled back with the rest").isFalse();
	}

	@Test
	@DisplayName("the core's own, for comparison: the same commit arrives as PlsqlExecutionException")
	void core_commit_fails_as_plsql_execution_exception() {
		PlsqlTransactions transactions = PlsqlTransactions.of(dataSource);

		assertThatThrownBy(() -> transactions.run(tx -> breakAtCommit(tx.connection(), 5001)))
				.isInstanceOf(PlsqlExecutionException.class);
	}

	@Test
	@DisplayName("a connection that cannot be obtained arrives as the DataAccessException a JdbcTemplate would give, and the block never runs")
	void connection_fails_as_data_access_exception() {
		AtomicBoolean ran = new AtomicBoolean();
		PlsqlTransactions transactions = SpringPlsqlTransactions.of(unreachable());

		assertThatThrownBy(() -> transactions.run(tx -> ran.set(true)))
				.isInstanceOf(RecoverableDataAccessException.class)
				.hasRootCauseInstanceOf(SQLRecoverableException.class);

		assertThat(ran).isFalse();
	}

	@Test
	@DisplayName("the settings' own translator is used as it is, as SpringPlsqlPackages.create does")
	void settings_translator_wins() {
		PlsqlSettings settings = PlsqlSettings.defaults()
				.withExceptionTranslator(failure -> new IllegalArgumentException("own: " + failure.cause().getMessage()));
		PlsqlTransactions transactions = SpringPlsqlTransactions.of(dataSource, settings);

		assertThatThrownBy(() -> transactions.run(tx -> breakAtCommit(tx.connection(), 5002)))
				.isExactlyInstanceOf(IllegalArgumentException.class)
				.hasMessageStartingWith("own: ORA-02091");
	}

	@Test
	@DisplayName("settings without a translator get Spring's, and keep the rest")
	void settings_without_translator() {
		PlsqlSettings settings = PlsqlSettings.defaults().withBind(PlsqlSettings.defaults().bind());

		assertThatThrownBy(() -> SpringPlsqlTransactions.of(dataSource, settings)
				.run(tx -> breakAtCommit(tx.connection(), 5003)))
				.isInstanceOf(DataAccessException.class);
		assertThat(settings.exceptionTranslator()).as("the settings passed are not changed").isEmpty();
	}

	@Test
	@DisplayName("what the block throws comes out as it was: a routine's error stays PlsqlRoutineRaisedException")
	void block_exceptions_come_out_as_they_are() {
		PlsqlTransactions transactions = SpringPlsqlTransactions.of(dataSource);

		assertThatThrownBy(() -> transactions.run(tx -> {
			Fixture inBlock = tx.using(fixture);
			inBlock.insertItem(5010);
			inBlock.raiseError();
		}))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.satisfies(e -> assertThat(((PlsqlRoutineRaisedException) e).getCode()).isEqualTo(20100));
		assertThat(exists(5010)).as("rolled back").isFalse();

		Exception checked = new Exception("checked");
		assertThatThrownBy(() -> transactions.run(tx -> {
			tx.using(fixture).insertItem(5011);
			throw checked;
		})).isSameAs(checked);
		assertThat(exists(5011)).as("rolled back").isFalse();
	}

	// ── the block itself ──────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("commits when the block returns, and the result comes back after the commit")
	void commits() {
		int result = SpringPlsqlTransactions.of(dataSource).runWithResult(tx -> {
			tx.using(fixture).insertItem(5020);
			return 7;
		});

		assertThat(result).isEqualTo(7);
		assertThat(exists(5020)).isTrue();
	}

	@Test
	@DisplayName("a block's interface, through tx.using, runs in the block's session")
	void using_runs_in_the_block_session() throws SQLException {
		SpringPlsqlTransactions.of(dataSource).run(tx -> {
			int session;
			try (Statement statement = tx.connection().createStatement();
					var rows = statement.executeQuery("select sys_context('userenv', 'sid') from dual")) {
				rows.next();
				session = rows.getInt(1);
			}
			assertThat(tx.using(fixture).sessionId()).isEqualTo(session);
		});
	}

	// ── the refusals ──────────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("an interface of the same DataSource, called without tx.using, is refused, and nothing is kept")
	void interface_without_using_is_refused() {
		AtomicBoolean ran = new AtomicBoolean();

		assertThatThrownBy(() -> SpringPlsqlTransactions.of(dataSource).run(tx -> {
			tx.using(fixture).insertItem(5030);
			fixture.insertItem(5031);
			ran.set(true);
		}))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("call it through tx.using(...)");

		assertThat(ran).isFalse();
		assertThat(exists(5030)).isFalse();
		assertThat(exists(5031)).isFalse();
	}

	@Test
	@DisplayName("given Spring's TransactionAwareDataSourceProxy, the refusal still knows the interfaces' DataSource")
	void transaction_aware_proxy_is_the_same_data_source() {
		PlsqlTransactions transactions = SpringPlsqlTransactions.of(new TransactionAwareDataSourceProxy(dataSource));

		assertThatThrownBy(() -> transactions.run(tx -> fixture.insertItem(5040)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("call it through tx.using(...)");

		transactions.run(tx -> tx.using(fixture).insertItem(5041));
		assertThat(exists(5041)).as("committed through the proxy's connection").isTrue();
	}

	@Test
	@DisplayName("an interface of another DataSource stays allowed inside the block, as in the core")
	void interface_of_another_data_source() {
		Fixture other = SpringPlsqlPackages.create(Fixture.class, TestDatabase.newDataSource());

		SpringPlsqlTransactions.of(dataSource).run(tx -> {
			tx.using(fixture).insertItem(5050);
			other.insertItem(5051);
		});

		assertThat(exists(5050)).isTrue();
		assertThat(exists(5051)).isTrue();
	}

	@Test
	@DisplayName("a block inside a Spring transaction is still refused before it runs")
	void block_inside_spring_transaction() {
		TransactionTemplate spring = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
		AtomicBoolean ran = new AtomicBoolean();

		spring.executeWithoutResult(status -> assertThatThrownBy(
				() -> SpringPlsqlTransactions.of(dataSource).run(tx -> ran.set(true)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a Spring transaction is active on this thread"));

		assertThat(ran).isFalse();
	}

	@Configuration
	@EnablePlsqlPackages("io.github.rponte.penitent.spring.scan")
	static class Application {

		@org.springframework.context.annotation.Bean
		DataSource dataSource() {
			return dataSource;
		}

		@org.springframework.context.annotation.Bean
		DataSourceTransactionManager transactionManager(DataSource dataSource) {
			return new DataSourceTransactionManager(dataSource);
		}
	}

	@Test
	@DisplayName("a Spring transaction inside a block is still refused before it begins, and the block rolls back")
	void spring_transaction_inside_block() {
		try (var context = new AnnotationConfigApplicationContext(Application.class)) {
			TransactionTemplate spring = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
			AtomicBoolean ran = new AtomicBoolean();

			assertThatThrownBy(() -> SpringPlsqlTransactions.of(dataSource).run(tx -> {
				tx.using(fixture).insertItem(5060);
				spring.executeWithoutResult(status -> ran.set(true));
			}))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("a PlsqlTransaction is open on this thread");

			assertThat(ran).isFalse();
			assertThat(exists(5060)).isFalse();
		}
	}

	@Test
	@DisplayName("@EnablePlsqlPackages registers no PlsqlTransactions: an application that uses it declares one")
	void annotation_registers_none() {
		try (var context = new AnnotationConfigApplicationContext(Application.class)) {
			assertThat(context.getBeanNamesForType(PlsqlTransactions.class)).isEmpty();
		}
	}

	// ── its arguments ─────────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("a null DataSource or settings is refused when it is created, not when a block runs")
	void nulls_are_refused() {
		assertThatThrownBy(() -> SpringPlsqlTransactions.of(null))
				.isInstanceOf(NullPointerException.class).hasMessage("dataSource");
		assertThatThrownBy(() -> SpringPlsqlTransactions.of(null, PlsqlSettings.defaults()))
				.isInstanceOf(NullPointerException.class).hasMessage("dataSource");
		assertThatThrownBy(() -> SpringPlsqlTransactions.of(dataSource, null))
				.isInstanceOf(NullPointerException.class).hasMessage("settings");
	}

	/** A DataSource whose database cannot be reached, as a pool's would be with the database down. */
	private static DataSource unreachable() {
		return new DataSource() {
			@Override
			public Connection getConnection() throws SQLException {
				throw new SQLRecoverableException("IO Error: The Network Adapter could not establish the connection",
						"08006", 17002);
			}

			@Override
			public Connection getConnection(String username, String password) throws SQLException {
				return getConnection();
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
		};
	}
}
