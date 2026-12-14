package io.github.rponte.penitent.boot;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

import org.junit.jupiter.api.DisplayName;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.core.annotation.Order;
import org.springframework.transaction.ConfigurableTransactionManager;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.boot.app.Application;
import io.github.rponte.penitent.boot.app.Arithmetic;
import io.github.rponte.penitent.boot.app.Orders;
import io.github.rponte.penitent.boot.broken.BrokenHandMade;
import io.github.rponte.penitent.boot.broken.BrokenScanned;
import io.github.rponte.penitent.boot.other.Invoices;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.spring.EnablePlsqlPackages;
import io.github.rponte.penitent.spring.PlsqlPackageFactoryBean;
import io.github.rponte.penitent.spring.PlsqlPackagesValidator;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * The autoconfiguration alone, without a database: creating a proxy opens no connection, so a
 * {@code DataSource} that refuses every connection is enough, and shows that validation did run.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlsqlAutoConfigurationTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
			.withUserConfiguration(Application.class)
			.withBean(DataSource.class, PlsqlAutoConfigurationTest::unavailable);

	@Test
	@DisplayName("registers the interfaces of the application's package, and nothing outside it")
	void registers_application_interfaces() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(Orders.class).hasSingleBean(Arithmetic.class);
			assertThat(context).doesNotHaveBean(Orders.Nested.class).doesNotHaveBean(Invoices.class);
			assertThat(context.getBeanNamesForType(Orders.class)).containsExactly(Orders.class.getName());
		});
	}

	@Test
	@DisplayName("the transaction manager Spring Boot creates refuses, once, a Spring transaction inside a PlsqlTransaction")
	void refusal_on_boot_transaction_manager() {
		runner.withConfiguration(AutoConfigurations.of(TransactionManagerCustomizationAutoConfiguration.class,
				DataSourceTransactionManagerAutoConfiguration.class))
				.run(context -> assertThat(context.getBean(ConfigurableTransactionManager.class)
						.getTransactionExecutionListeners())
						.filteredOn(listener -> listener.getClass().getName().startsWith("io.github.rponte.penitent."))
						.hasSize(1));
	}

	@Test
	@DisplayName("without a DataSource, it does nothing")
	void without_data_source() {
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class)
				.run(context -> assertThat(context).hasNotFailed()
						.doesNotHaveBean(Orders.class).doesNotHaveBean(PlsqlSettings.class)
						.doesNotHaveBean(PlsqlTransactions.class));
	}

	@Configuration
	static class TwoDataSources {

		@Bean
		DataSource first() {
			return unavailable();
		}

		@Bean
		DataSource second() {
			return unavailable();
		}
	}

	@Configuration
	static class PrimaryDataSource {

		@Bean
		@Primary
		DataSource main() {
			return unavailable();
		}

		@Bean
		DataSource reports() {
			return unavailable();
		}
	}

	@Test
	@DisplayName("with two DataSources it backs off, and with a primary one it uses it")
	void several_data_sources() {
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class, TwoDataSources.class)
				.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Orders.class));
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withUserConfiguration(Application.class, PrimaryDataSource.class)
				.run(context -> assertThat(context).hasSingleBean(Orders.class));
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = Invoices.class)
	static class ExplicitPackages {
	}

	@Test
	@DisplayName("an @EnablePlsqlPackages in the application wins: only its packages are scanned")
	void explicit_packages_win() {
		runner.withUserConfiguration(ExplicitPackages.class).run(context -> {
			assertThat(context).hasSingleBean(Invoices.class);
			assertThat(context).doesNotHaveBean(Orders.class);
		});
	}

	@Test
	@DisplayName("penitent.bind sets the default bind, which is BY_POSITION when unset")
	void bind_property() {
		runner.run(context -> assertThat(context.getBean(PlsqlSettings.class).bind()).isEqualTo(PlsqlBind.BY_POSITION));
		runner.withPropertyValues("penitent.bind=BY_NAME")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class).bind()).isEqualTo(PlsqlBind.BY_NAME));
	}

	@Test
	@DisplayName("penitent.bind=DEFAULT is refused at startup, naming the property")
	void bind_default_refused() {
		runner.withPropertyValues("penitent.bind=DEFAULT").run(context -> assertThat(context).hasFailed()
				.getFailure().rootCause().hasMessageContaining("penitent.bind must be BY_POSITION or BY_NAME"));
	}

	@Test
	@DisplayName("penitent.features.* turns a feature on or off, in kebab-case or as the constant; unset, its default")
	void feature_property() {
		runner.run(context -> assertThat(context.getBean(PlsqlSettings.class)
				.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue());
		runner.withPropertyValues("penitent.features.follow-synonyms-on-error=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse());
		runner.withPropertyValues("penitent.features.FOLLOW_SYNONYMS_ON_ERROR=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse());
		runner.withPropertyValues("penitent.features.follow-synonyms-on-error=true")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue());
	}

	@Test
	@DisplayName("penitent.features.check-not-null-record-fields: on unset, off when set so (#483)")
	void check_not_null_record_fields_property() {
		runner.run(context -> assertThat(context.getBean(PlsqlSettings.class)
				.isEnabled(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS)).isTrue());
		runner.withPropertyValues("penitent.features.check-not-null-record-fields=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS)).isFalse());
	}

	@Test
	@DisplayName("a feature from an environment variable, PENITENT_FEATURES_FOLLOW_SYNONYMS_ON_ERROR, or a system property")
	void feature_from_the_environment() {
		runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
				new org.springframework.core.env.SystemEnvironmentPropertySource("test-systemEnvironment",
						java.util.Map.of("PENITENT_FEATURES_FOLLOW_SYNONYMS_ON_ERROR", "false"))))
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse());
		runner.withSystemProperties("penitent.features.follow-synonyms-on-error=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse());
	}

	@Test
	@DisplayName("a feature that does not exist, or a value that is not a boolean, is refused at startup")
	void feature_unknown_refused() {
		runner.withPropertyValues("penitent.features.follow-synonym-on-error=false")
				.run(context -> assertThat(context).hasFailed());
		runner.withPropertyValues("penitent.features.follow-synonyms-on-error=nope")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	@DisplayName("customizers apply on top of penitent.features")
	void feature_then_customizer() {
		runner.withBean(PlsqlSettingsCustomizer.class,
				() -> settings -> settings.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, true))
				.withPropertyValues("penitent.features.follow-synonyms-on-error=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue());
	}

	@Test
	@DisplayName("a PlsqlSettings bean of the application wins, and penitent.features set with it is a warning")
	void own_settings_win_over_features(CapturedOutput output) {
		runner.withUserConfiguration(OwnSettings.class)
				.withPropertyValues("penitent.features.follow-synonyms-on-error=false")
				.run(context -> assertThat(context.getBean(PlsqlSettings.class)
						.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue());
		assertThat(output).contains("penitent.features.follow-synonyms-on-error is set but not applied: a"
				+ " PlsqlSettings bean is defined");
	}

	record Tag(String value) {
	}

	@Configuration
	static class Customizers {

		static final PlsqlConverters TAGS = PlsqlConverters.of(PlsqlConverter.ofNullable(Tag.class, String.class,
				Tag::value, Tag::new));

		@Bean
		@Order(2)
		PlsqlSettingsCustomizer byName() {
			return settings -> settings.withBind(PlsqlBind.BY_NAME);
		}

		@Bean
		@Order(1)
		PlsqlSettingsCustomizer converters() {
			return settings -> settings.withConverters(TAGS).withBind(PlsqlBind.BY_POSITION);
		}
	}

	@Test
	@DisplayName("customizers apply on top of the properties, in @Order")
	void customizers() {
		runner.withUserConfiguration(Customizers.class).withPropertyValues("penitent.bind=BY_POSITION").run(context -> {
			PlsqlSettings settings = context.getBean(PlsqlSettings.class);
			assertThat(settings.converters()).isSameAs(Customizers.TAGS);
			assertThat(settings.bind()).as("the later customizer wins").isEqualTo(PlsqlBind.BY_NAME);
		});
	}

	@Configuration
	static class OwnSettings {

		static final PlsqlSettings SETTINGS = PlsqlSettings.defaults();

		@Bean
		PlsqlSettings mySettings() {
			return SETTINGS;
		}
	}

	@Test
	@DisplayName("a PlsqlSettings bean of the application wins, and penitent.bind set with it is a warning")
	void own_settings_win(CapturedOutput output) {
		runner.withUserConfiguration(OwnSettings.class, Customizers.class).withPropertyValues("penitent.bind=BY_NAME")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(context.getBean(PlsqlSettings.class)).isSameAs(OwnSettings.SETTINGS);
				});
		assertThat(output).contains("penitent.bind is set but not applied: a PlsqlSettings bean is defined");
	}

	@Test
	@DisplayName("without penitent.bind, a PlsqlSettings bean of the application is no warning")
	void own_settings_without_properties(CapturedOutput output) {
		runner.withUserConfiguration(OwnSettings.class).run(context -> assertThat(context).hasNotFailed());
		assertThat(output).doesNotContain("penitent.bind is set but not applied");
	}

	@Test
	@DisplayName("validation is off by default: the context starts without the database")
	void validation_off_by_default() {
		runner.run(context -> {
			assertThat(context).hasNotFailed().doesNotHaveBean(PlsqlPackagesValidator.class);
			assertThat(context.getBeansOfType(PlsqlPackageFactoryBean.class)).hasSize(2);
		});
	}

	@Test
	@DisplayName("penitent.validation.enabled checks every interface at startup, so without the database it stops")
	void validation_enabled() {
		runner.withPropertyValues("penitent.validation.enabled=true").run(context -> assertThat(context).hasFailed()
				.getFailure().rootCause().hasMessage("database is down"));
	}

	@Test
	@DisplayName("penitent.validation.enabled also covers interfaces registered by @EnablePlsqlPackages")
	void validation_covers_explicit_packages() {
		runner.withUserConfiguration(ExplicitPackages.class).withPropertyValues("penitent.validation.enabled=true")
				.run(context -> assertThat(context).hasFailed());
	}

	/** The same interface, validated in its own bean method, as spring.md shows for a bean created by hand (#231). */
	@Configuration
	static class HandMadeValidated {

		@Bean
		Orders.Nested handMade(DataSource dataSource) {
			Orders.Nested orders = SpringPlsqlPackages.create(Orders.Nested.class, dataSource);
			PlsqlPackages.validate(orders);
			return orders;
		}
	}

	@Test
	@DisplayName("an interface created by hand as a bean, validated in its bean method: with the database down, the"
			+ " context does not start (#231)")
	void hand_made_bean_validated_in_its_method() {
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
				.withBean(DataSource.class, PlsqlAutoConfigurationTest::unavailable)
				.withUserConfiguration(HandMadeValidated.class)
				.run(context -> assertThat(context).hasFailed().getFailure().rootCause()
						.hasMessage("database is down"));
	}

	/** An interface created by hand whose block validate refuses without a database, and an interface scanned the same. */
	@Configuration
	static class BrokenHandMadeBean {

		@Bean
		BrokenHandMade.Reports brokenHandMade(DataSource dataSource) {
			return SpringPlsqlPackages.create(BrokenHandMade.Reports.class, dataSource);
		}
	}

	/** The same, wrapped by Spring's AOP, as @Transactional or @Validated wrap a bean. */
	@Configuration
	static class BrokenHandMadeWrapped {

		@Bean
		BrokenHandMade.Reports brokenHandMade(DataSource dataSource) {
			ProxyFactory factory = new ProxyFactory(SpringPlsqlPackages.create(BrokenHandMade.Reports.class, dataSource));
			factory.addAdvice((MethodInterceptor) MethodInvocation::proceed);
			return (BrokenHandMade.Reports) factory.getProxy();
		}
	}

	@Configuration
	static class BrokenHandMadeLazy {

		@Bean
		@Lazy
		BrokenHandMade.Reports brokenHandMade(DataSource dataSource) {
			return SpringPlsqlPackages.create(BrokenHandMade.Reports.class, dataSource);
		}
	}

	@Configuration
	static class BrokenHandMadePrototype {

		@Bean
		@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
		BrokenHandMade.Reports brokenHandMade(DataSource dataSource) {
			return SpringPlsqlPackages.create(BrokenHandMade.Reports.class, dataSource);
		}
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = BrokenScanned.class)
	static class BrokenScan {
	}

	@Configuration
	@EnablePlsqlPackages(basePackageClasses = BrokenScanned.class, validateOnStartup = true)
	static class BrokenScanValidated {
	}

	private final ApplicationContextRunner withoutScan = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(PlsqlAutoConfiguration.class))
			.withBean(DataSource.class, PlsqlAutoConfigurationTest::unavailable);

	@Test
	@DisplayName("penitent.validation.enabled checks an interface created by hand as a bean too (#231)")
	void validation_covers_hand_made_beans() {
		withoutScan.withUserConfiguration(BrokenHandMadeBean.class).withPropertyValues("penitent.validation.enabled=true")
				.run(context -> assertThat(context).hasFailed().getFailure().rootCause()
						.hasMessageContaining("handMade(int)").hasMessageContaining("[absent]"));
		withoutScan.withUserConfiguration(BrokenHandMadeBean.class)
				.run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	@DisplayName("and one wrapped by Spring's AOP, as @Transactional or @Validated wrap it")
	void validation_covers_wrapped_hand_made_beans() {
		withoutScan.withUserConfiguration(BrokenHandMadeWrapped.class)
				.withPropertyValues("penitent.validation.enabled=true")
				.run(context -> assertThat(context).hasFailed().getFailure().rootCause()
						.hasMessageContaining("handMade(int)"));
	}

	@Test
	@DisplayName("but not a lazy one, which it would have to create, nor a prototype")
	void validation_skips_lazy_and_prototype_beans() {
		withoutScan.withUserConfiguration(BrokenHandMadeLazy.class).withPropertyValues("penitent.validation.enabled=true")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(context.getBeanFactory().containsSingleton("brokenHandMade")).isFalse();
				});
		withoutScan.withUserConfiguration(BrokenHandMadePrototype.class)
				.withPropertyValues("penitent.validation.enabled=true")
				.run(context -> assertThat(context).hasNotFailed());
	}

	/** Another library's factory, whose object is made only when asked for. */
	static final class LazyFactory implements FactoryBean<StringBuilder> {

		static final AtomicInteger MADE = new AtomicInteger();

		@Override
		public StringBuilder getObject() {
			MADE.incrementAndGet();
			return new StringBuilder();
		}

		@Override
		public Class<?> getObjectType() {
			return StringBuilder.class;
		}
	}

	@Configuration
	static class OtherFactory {

		@Bean
		LazyFactory lazyFactory() {
			return new LazyFactory();
		}
	}

	@Test
	@DisplayName("looking for the interfaces does not make the object of another library's FactoryBean")
	void validation_leaves_other_factories_alone() {
		LazyFactory.MADE.set(0);
		withoutScan.withUserConfiguration(OtherFactory.class).withPropertyValues("penitent.validation.enabled=true")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(LazyFactory.MADE).hasValue(0);
				});
	}

	@Test
	@DisplayName("a scanned interface and one created by hand, each validated once")
	void validation_covers_each_interface_once() {
		withoutScan.withUserConfiguration(BrokenScan.class, BrokenHandMadeBean.class)
				.withPropertyValues("penitent.validation.enabled=true")
				.run(context -> assertThat(context).hasFailed().getFailure()
						.hasMessageStartingWith("2 interfaces do not match the database:")
						.hasMessageContaining("scanned(int)").hasMessageContaining("handMade(int)"));
	}

	@Test
	@DisplayName("at DEBUG, the log says how many interfaces it found among how many beans, and how long looking took")
	void validation_logs_the_search(CapturedOutput output) {
		Logger logger = (Logger) LoggerFactory.getLogger(PlsqlPackagesValidator.class);
		Level before = logger.getLevel();
		logger.setLevel(Level.DEBUG);
		try {
			withoutScan.withUserConfiguration(BrokenScan.class, BrokenHandMadeBean.class)
					.withPropertyValues("penitent.validation.enabled=true")
					.run(context -> assertThat(context).hasFailed());
		} finally {
			logger.setLevel(before);
		}
		assertThat(output).containsPattern("Found 2 PL/SQL interface\\(s\\) among \\d+ beans in \\d+\\.\\d{2} ms");
	}

	@Test
	@DisplayName("@EnablePlsqlPackages(validateOnStartup = true) checks only the interfaces it found, not one created by"
			+ " hand")
	void validate_on_startup_skips_hand_made_beans() {
		withoutScan.withUserConfiguration(BrokenScanValidated.class, BrokenHandMadeBean.class)
				.run(context -> assertThat(context).hasFailed().getFailure().rootCause()
						.hasMessageContaining("scanned(int)").hasMessageNotContaining("handMade(int)"));
	}

	private static DataSource unavailable() {
		return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> {
					if (method.getName().equals("getConnection")) {
						throw new SQLException("database is down");
					}
					if (method.getName().equals("toString")) {
						return "unavailable DataSource";
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}
}
