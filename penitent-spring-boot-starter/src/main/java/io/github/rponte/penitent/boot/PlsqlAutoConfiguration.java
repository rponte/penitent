package io.github.rponte.penitent.boot;

import java.util.Arrays;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.MethodMetadata;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.spring.EnablePlsqlPackages;
import io.github.rponte.penitent.spring.PlsqlPackagesValidator;
import io.github.rponte.penitent.spring.SpringPlsqlTransactions;

/**
 * Registers the interfaces of the application's packages as beans, as {@link EnablePlsqlPackages}
 * would, and builds the {@link PlsqlSettings} from the {@code penitent.*} properties.
 *
 * <ul>
 * <li>It needs a single {@code DataSource}, or a primary one. With several, declare
 * {@code @EnablePlsqlPackages(dataSource = "...")}.
 * <li>A {@code PlsqlSettings} bean of the application wins, and then the {@code penitent.*} settings
 * properties do not apply; a warning at startup says which ones are set. To keep them and add
 * converters or a translator, declare a {@link PlsqlSettingsCustomizer} instead.
 * <li>A {@link PlsqlTransactions}, from {@link SpringPlsqlTransactions}, for the blocks of an application moving to
 * Spring's transactions; one of the application wins. In a Spring application, Spring owns the transactions.
 * <li>{@code penitent.validation.enabled} checks against the database at startup every interface of the
 * context: registered by the starter's scan or by an {@code @EnablePlsqlPackages}, or created by hand as a
 * bean, with {@code SpringPlsqlPackages.create}; not a lazy bean not yet created, nor one of another scope (#231).
 * </ul>
 */
// names the DataSource autoconfiguration instead of its class: in Spring Boot 4 it lives in its own
// module, which the starter does not need
@AutoConfiguration(afterName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@ConditionalOnClass({ PlsqlPackages.class, DataSource.class })
@ConditionalOnSingleCandidate(DataSource.class)
@EnableConfigurationProperties(PlsqlProperties.class)
@Import(PlsqlPackagesAutoRegistrar.class)
public class PlsqlAutoConfiguration implements SmartInitializingSingleton, BeanFactoryAware {

	private static final Log LOG = LogFactory.getLog(PlsqlAutoConfiguration.class);

	private final PlsqlProperties properties;
	private ConfigurableListableBeanFactory beanFactory;

	public PlsqlAutoConfiguration(PlsqlProperties properties) {
		this.properties = properties;
	}

	@Override
	public void setBeanFactory(BeanFactory beanFactory) {
		this.beanFactory = (ConfigurableListableBeanFactory) beanFactory;
	}

	@Bean
	@ConditionalOnMissingBean
	PlsqlSettings plsqlSettings(ObjectProvider<PlsqlSettingsCustomizer> customizers) {
		PlsqlSettings settings = PlsqlSettings.defaults();
		if (properties.getBind() != null) {
			settings = settings.withBind(properties.getBind());
		}
		for (Map.Entry<PlsqlFeature, Boolean> feature : properties.getFeatures().entrySet()) {
			settings = settings.withFeature(feature.getKey(), feature.getValue());
		}
		for (PlsqlSettingsCustomizer customizer : customizers.orderedStream().toList()) {
			settings = java.util.Objects.requireNonNull(customizer.customize(settings),
					() -> customizer + " returned null; return the settings to use");
		}
		return settings;
	}

	/**
	 * For the blocks of an application that moves to Spring's transactions a piece at a time (#245): on the
	 * {@code DataSource} and with the {@code PlsqlSettings} the interfaces use, so that it fails as they do, with
	 * Spring's exceptions, and the refusal of an interface called inside a block without {@code tx.using} knows
	 * them. It keeps every refusal; new code uses Spring's transactions.
	 */
	@Bean
	@ConditionalOnMissingBean
	PlsqlTransactions plsqlTransactions(DataSource dataSource, PlsqlSettings settings) {
		return SpringPlsqlTransactions.of(dataSource, settings);
	}

	@Bean
	@ConditionalOnBooleanProperty("penitent.validation.enabled")
	static PlsqlPackagesValidator plsqlPackagesValidator() {
		return PlsqlPackagesValidator.all();
	}

	/**
	 * Spring Boot ignores the properties of a bean the application replaced, without a word. Here a
	 * warning says so, because a {@code penitent.bind} or a {@code penitent.features.*} that does not apply
	 * changes how values are bound, or how an error is found. It reads the bean definitions, not the beans,
	 * so it holds with lazy initialization.
	 */
	@Override
	public void afterSingletonsInstantiated() {
		java.util.List<String> set = new java.util.ArrayList<>();
		if (properties.getBind() != null) {
			set.add("penitent.bind");
		}
		properties.getFeatures().keySet().forEach(feature -> set.add("penitent.features."
				+ feature.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-')));
		if (set.isEmpty() || settingsFromStarter()) {
			return;
		}
		LOG.warn(String.join(", ", set) + (set.size() == 1 ? " is" : " are") + " set but not applied: a"
				+ " PlsqlSettings bean is defined, and it wins. Set " + (set.size() == 1 ? "it" : "them") + " in that"
				+ " bean, or replace it with a PlsqlSettingsCustomizer to keep the penitent.* properties.");
	}

	private boolean settingsFromStarter() {
		return Arrays.stream(beanFactory.getBeanNamesForType(PlsqlSettings.class, true, false))
				.map(beanFactory::getBeanDefinition)
				.anyMatch(definition -> definition instanceof AnnotatedBeanDefinition annotated
						&& factoryMethodOfThisClass(annotated.getFactoryMethodMetadata()));
	}

	private static boolean factoryMethodOfThisClass(MethodMetadata method) {
		return method != null && PlsqlAutoConfiguration.class.getName().equals(method.getDeclaringClassName());
	}
}
