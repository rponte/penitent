package io.github.rponte.penitent.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.boot.app.Application;
import io.github.rponte.penitent.boot.app.Orders;
import io.github.rponte.penitent.boot.other.Invoices;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.spring.EnablePlsqlPackages;

/**
 * The {@link PlsqlTransactions} bean of the starter, for an application that moves to Spring's transactions a piece
 * at a time: the {@code DataSource} and the {@code PlsqlSettings} of the interfaces next to it, Spring's exceptions,
 * and every refusal. Without a database: each {@code DataSource} here hands out connections that take a
 * transaction's calls, run no SQL, and fail at the commit when told to.
 */
class PlsqlTransactionsBeanTest {

	/** A constraint checked at the commit, as Oracle reports it. */
	private static final SQLException CHECK_AT_COMMIT = new SQLException(
			"ORA-02091: transaction rolled back\nORA-02290: check constraint (SHOP.POSITIVE) violated", "23000", 2091);

	/** Connections of one database, counted, whose commit fails when {@link #failCommit} is set. */
	static final class Database {

		final AtomicInteger connectionsTaken = new AtomicInteger();
		final AtomicBoolean failCommit = new AtomicBoolean();
		final DataSource dataSource = dataSource(this);
	}

	private final Database database = new Database();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
			.withUserConfiguration(Application.class)
			.withBean(DataSource.class, () -> database.dataSource);

	// ── the bean ──────────────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("registers one PlsqlTransactions, on the DataSource the interfaces use")
	void registers_one() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(PlsqlTransactions.class);

			context.getBean(PlsqlTransactions.class).run(tx -> {
			});
			assertThat(database.connectionsTaken).hasValue(1);
		});
	}

	@Test
	@DisplayName("a commit that fails arrives as Spring's DataAccessException, as from the interfaces")
	void commit_fails_as_data_access_exception() {
		runner.run(context -> {
			database.failCommit.set(true);

			assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> {
			}))
					.isInstanceOf(DataIntegrityViolationException.class)
					.hasRootCause(CHECK_AT_COMMIT);
		});
	}

	@Test
	@DisplayName("a connection that cannot be obtained arrives as Spring's DataAccessException")
	void connection_fails_as_data_access_exception() {
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class)
				.withBean(DataSource.class, () -> new CountingDataSource().dataSource())
				.run(context -> assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> {
				})).isInstanceOf(DataAccessException.class).hasRootCauseMessage("database is down"));
	}

	@Configuration
	static class TranslatorCustomizer {

		@Bean
		PlsqlSettingsCustomizer translator() {
			return settings -> settings.withExceptionTranslator(
					failure -> new IllegalArgumentException("customized: " + failure.cause().getMessage()));
		}
	}

	@Test
	@DisplayName("built with the starter's PlsqlSettings: a customizer's translator is used as it is")
	void starter_settings() {
		runner.withUserConfiguration(TranslatorCustomizer.class).run(context -> {
			database.failCommit.set(true);

			assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> {
			}))
					.isExactlyInstanceOf(IllegalArgumentException.class)
					.hasMessageStartingWith("customized: ORA-02091");
		});
	}

	@Configuration
	static class OwnSettings {

		@Bean
		PlsqlSettings mySettings() {
			return PlsqlSettings.defaults().withExceptionTranslator(
					failure -> new IllegalArgumentException("own: " + failure.cause().getMessage()));
		}
	}

	@Test
	@DisplayName("with a PlsqlSettings bean of the application, that one is used, as by the interfaces")
	void own_settings() {
		runner.withUserConfiguration(OwnSettings.class).run(context -> {
			database.failCommit.set(true);

			assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> {
			}))
					.isExactlyInstanceOf(IllegalArgumentException.class)
					.hasMessageStartingWith("own: ORA-02091");
		});
	}

	@Configuration
	static class OwnTransactions {

		static final PlsqlTransactions TRANSACTIONS = PlsqlTransactions.of(unusedDataSource());

		@Bean
		PlsqlTransactions myTransactions() {
			return TRANSACTIONS;
		}
	}

	@Test
	@DisplayName("a PlsqlTransactions bean of the application wins, and the starter adds none")
	void own_transactions_win() {
		runner.withUserConfiguration(OwnTransactions.class).run(context -> {
			assertThat(context).hasSingleBean(PlsqlTransactions.class);
			assertThat(context.getBean(PlsqlTransactions.class)).isSameAs(OwnTransactions.TRANSACTIONS);
		});
	}

	@Test
	@DisplayName("with two DataSources and none primary, the starter steps aside, the bean with it")
	void two_data_sources() {
		Database other = new Database();
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class)
				.withBean("first", DataSource.class, () -> database.dataSource)
				.withBean("second", DataSource.class, () -> other.dataSource)
				.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PlsqlTransactions.class));
	}

	@Test
	@DisplayName("with a primary DataSource, the bean uses it, as the interfaces do")
	void primary_data_source() {
		Database reports = new Database();
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class)
				.withBean("reports", DataSource.class, () -> reports.dataSource)
				.withBean("main", DataSource.class, () -> database.dataSource, definition -> definition.setPrimary(true))
				.run(context -> {
					PlsqlTransactions transactions = context.getBean(PlsqlTransactions.class);
					Orders orders = context.getBean(Orders.class);

					transactions.run(tx -> {
					});
					assertThat(database.connectionsTaken).hasValue(1);
					assertThat(reports.connectionsTaken).hasValue(0);

					assertThatThrownBy(() -> transactions.run(tx -> orders.countOrders()))
							.as("the interfaces' DataSource is the block's")
							.isInstanceOf(IllegalStateException.class)
							.hasMessageContaining("call it through tx.using(...)");
				});
	}

	@Configuration
	@EnablePlsqlPackages("io.github.rponte.penitent.boot.app")
	static class WithAnnotation {
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = Invoices.class, dataSource = "reports")
	static class ReportsInterfaces {
	}

	@Test
	@DisplayName("interfaces of @EnablePlsqlPackages on another DataSource are another resource for the bean: they run"
			+ " on their own inside its block, as in the core")
	void interfaces_of_another_data_source() {
		Database reports = new Database();
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class, ReportsInterfaces.class)
				.withBean("reports", DataSource.class, () -> reports.dataSource)
				.withBean("main", DataSource.class, () -> database.dataSource, definition -> definition.setPrimary(true))
				.run(context -> {
					Invoices invoices = context.getBean(Invoices.class);

					assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> invoices.countInvoices()))
							.as("not refused: it reached its own database, which runs no SQL")
							.isNotInstanceOf(IllegalStateException.class);
					assertThat(database.connectionsTaken).as("the block's").hasValue(1);
					assertThat(reports.connectionsTaken).as("the interface's own").hasValue(1);
				});
	}

	@Test
	@DisplayName("with @EnablePlsqlPackages as well, there is still one bean")
	void with_annotation() {
		runner.withUserConfiguration(WithAnnotation.class)
				.run(context -> assertThat(context).hasSingleBean(PlsqlTransactions.class));
	}

	// ── the refusals ──────────────────────────────────────────────────────────────────────────────

	@Test
	@DisplayName("an interface of the starter called inside a block without tx.using is refused before it takes a connection")
	void interface_without_using_is_refused() {
		runner.run(context -> {
			Orders orders = context.getBean(Orders.class);

			assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> orders.countOrders()))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("call it through tx.using(...)");
			assertThat(database.connectionsTaken).as("only the block's connection").hasValue(1);
		});
	}

	@Configuration
	static class WrapsDataSource {

		/** As a metrics or tracing library does: the DataSource bean becomes a wrapper of the pool. */
		@Bean
		static BeanPostProcessor wrapDataSource() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					return bean instanceof DataSource target ? wrapper(target) : bean;
				}
			};
		}
	}

	@Test
	@DisplayName("a DataSource that a library wraps: the bean and the interfaces get the same wrapper, and the refusal holds")
	void wrapped_data_source() {
		runner.withUserConfiguration(WrapsDataSource.class).run(context -> {
			Orders orders = context.getBean(Orders.class);
			PlsqlTransactions transactions = context.getBean(PlsqlTransactions.class);

			assertThatThrownBy(() -> transactions.run(tx -> orders.countOrders()))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("call it through tx.using(...)");
		});
	}

	/** A service of the application, with a Spring transaction. */
	public static class Service {

		private final AtomicBoolean ran = new AtomicBoolean();

		public boolean ran() {
			return ran.get();
		}

		@org.springframework.transaction.annotation.Transactional
		public void work() {
			ran.set(true);
		}

		@org.springframework.transaction.annotation.Transactional
		public void blockInside(PlsqlTransactions transactions) {
			transactions.run(tx -> ran.set(true));
		}
	}

	private ApplicationContextRunner withSpringTransactions() {
		return runner.withConfiguration(AutoConfigurations.of(DataSourceTransactionManagerAutoConfiguration.class,
				TransactionManagerCustomizationAutoConfiguration.class, TransactionAutoConfiguration.class))
				.withBean(Service.class);
	}

	@Test
	@DisplayName("the bean inside a @Transactional method is refused before it takes a connection")
	void bean_inside_transactional() {
		withSpringTransactions().run(context -> {
			Service service = context.getBean(Service.class);

			assertThatThrownBy(() -> service.blockInside(context.getBean(PlsqlTransactions.class)))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("a Spring transaction is active on this thread");
			assertThat(service.ran()).isFalse();
			assertThat(database.connectionsTaken).as("only Spring's connection").hasValue(1);
		});
	}

	@Test
	@DisplayName("a @Transactional method inside the bean's block is refused before Spring takes a connection")
	void transactional_inside_bean() {
		withSpringTransactions().run(context -> {
			Service service = context.getBean(Service.class);

			assertThatThrownBy(() -> context.getBean(PlsqlTransactions.class).run(tx -> service.work()))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("a PlsqlTransaction is open on this thread");
			assertThat(service.ran()).isFalse();
			assertThat(database.connectionsTaken).as("only the block's connection").hasValue(1);
		});
	}

	@Test
	@DisplayName("side by side: the bean's block, then a Spring transaction, each on its own connection")
	void side_by_side() {
		withSpringTransactions().run(context -> {
			context.getBean(PlsqlTransactions.class).run(tx -> {
			});
			context.getBean(TransactionTemplate.class).executeWithoutResult(status -> {
			});

			assertThat(database.connectionsTaken).hasValue(2);
		});
	}

	@Test
	@DisplayName("the core's own, for comparison: the same failed commit arrives as PlsqlExecutionException")
	void core_for_comparison() {
		database.failCommit.set(true);

		assertThatThrownBy(() -> PlsqlTransactions.of(database.dataSource).run(tx -> {
		})).isInstanceOf(PlsqlExecutionException.class);
	}

	// ── the databases ─────────────────────────────────────────────────────────────────────────────

	private static DataSource dataSource(Database database) {
		return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getConnection" -> {
						database.connectionsTaken.incrementAndGet();
						yield connection(database);
					}
					case "toString" -> "DataSource of a database without SQL";
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	private static Connection connection(Database database) {
		AtomicBoolean autoCommit = new AtomicBoolean(true);
		return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getAutoCommit" -> autoCommit.get();
					case "setAutoCommit" -> {
						autoCommit.set((Boolean) args[0]);
						yield null;
					}
					case "commit" -> {
						if (database.failCommit.get()) {
							throw CHECK_AT_COMMIT;
						}
						yield null;
					}
					case "rollback", "close" -> null;
					case "isClosed", "isReadOnly" -> false;
					case "getMetaData" -> null;
					case "toString" -> "Connection without SQL";
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	/** Another object for the same connections, as a metrics library's wrapper is. */
	private static DataSource wrapper(DataSource target) {
		return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> switch (method.getName()) {
					case "toString" -> "wrapper of " + target;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> method.invoke(target, args);
				});
	}

	private static DataSource unusedDataSource() {
		return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> {
					throw new UnsupportedOperationException(method.getName());
				});
	}
}
