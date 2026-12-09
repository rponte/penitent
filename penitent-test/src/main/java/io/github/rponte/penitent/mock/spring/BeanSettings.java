package io.github.rponte.penitent.mock.spring;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.HierarchicalBeanFactory;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;

import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.internal.proxy.Views;

/**
 * The settings of the application's proxy of an interface, in Spring's context, for {@code mocks.mock(Class)} (#395):
 * those of the context's bean of the interface; with none, those of its {@code PlsqlSettings} bean; with neither, the
 * defaults, as Penitent's own beans take them.
 *
 * <p>The beans are looked for as {@code PlsqlPackages.validate}'s startup validation does: among the singletons
 * already created, in this context and its ancestors. A lazy bean not created yet is not created for this, nor is a
 * bean of another scope, nor another library's {@code FactoryBean}'s object. A bean of the interface that is not
 * Penitent's proxy, as a Mockito mock in its place, is passed over.
 */
final class BeanSettings implements Function<Class<?>, PlsqlSettings> {

	/** The {@code FactoryBean} of an interface scanned by {@code @EnablePlsqlPackages}, which makes nothing new. */
	private static final String PENITENT_FACTORY_BEAN = "io.github.rponte.penitent.spring.PlsqlPackageFactoryBean";

	private final ConfigurableListableBeanFactory beans;

	BeanSettings(ConfigurableListableBeanFactory beans) {
		this.beans = beans;
	}

	@Override
	public PlsqlSettings apply(Class<?> type) {
		Map<String, PlsqlSettings> found = proxiesOf(type);
		if (found.isEmpty()) {
			return beans.getBeanProvider(PlsqlSettings.class).getIfUnique(PlsqlSettings::defaults);
		}
		PlsqlSettings first = found.values().iterator().next();
		if (found.values().stream().allMatch(settings -> alike(settings, first))) {
			return first;
		}
		throw new IllegalStateException("the context has " + found.size() + " beans of " + type.getName()
				+ " created with different settings, " + found.keySet() + ", and a mock binds and converts as one of"
				+ " them: mock the one the test stubs, as mocks.mock(bean), or give its settings, as mocks.mock("
				+ type.getSimpleName() + ".class, settings)");
	}

	/** By bean name, in order, each proxy once: a bean of an ancestor context with the same proxy is not counted. */
	private Map<String, PlsqlSettings> proxiesOf(Class<?> type) {
		Map<String, PlsqlSettings> found = new LinkedHashMap<>();
		Map<Object, Boolean> seen = new IdentityHashMap<>();
		BeanFactory factory = beans;
		while (factory != null) {
			// a parent context is the context, not its bean factory
			ConfigurableListableBeanFactory listable = factory instanceof ConfigurableApplicationContext context
					? context.getBeanFactory()
					: factory instanceof ConfigurableListableBeanFactory own ? own : null;
			if (listable != null) {
				String[] names = listable.getBeanNamesForType(type, false, false);
				Arrays.sort(names);
				for (String name : names) {
					if (listable.containsSingleton(name) && ownsObject(listable, name)) {
						Object bean = listable.getBean(name);
						if (Views.isProxy(bean) && seen.put(bean, Boolean.TRUE) == null) {
							found.putIfAbsent(name, Views.handlerOf(bean).settings());
						}
					}
				}
			}
			factory = factory instanceof HierarchicalBeanFactory hierarchical ? hierarchical.getParentBeanFactory() : null;
		}
		return found;
	}

	/**
	 * Whether asking for {@code name}'s bean makes nothing new: a bean, or the interface of Penitent's
	 * {@code FactoryBean}. Another library's {@code FactoryBean} may make its object only when asked for.
	 */
	private static boolean ownsObject(ConfigurableListableBeanFactory factory, String name) {
		return !factory.isFactoryBean(name) || factory.getBean(BeanFactory.FACTORY_BEAN_PREFIX + name).getClass()
				.getName().equals(PENITENT_FACTORY_BEAN);
	}

	/**
	 * Whether a mock describes alike with either: the same bind, the same converters, a translator of the same
	 * class and the same features. Spring gives each bean a translator of its own, of one class, when the settings
	 * have none.
	 */
	private static boolean alike(PlsqlSettings one, PlsqlSettings other) {
		return one == other || one.bind() == other.bind() && one.converters() == other.converters()
				&& Objects.equals(translatorClass(one), translatorClass(other)) && sameFeatures(one, other);
	}

	/** A feature changes how a mock describes a routine too, as how it finds an error (#394). */
	private static boolean sameFeatures(PlsqlSettings one, PlsqlSettings other) {
		return Arrays.stream(PlsqlFeature.values())
				.allMatch(feature -> one.isEnabled(feature) == other.isEnabled(feature));
	}

	private static Class<?> translatorClass(PlsqlSettings settings) {
		return settings.exceptionTranslator().map(Object::getClass).orElse(null);
	}
}
