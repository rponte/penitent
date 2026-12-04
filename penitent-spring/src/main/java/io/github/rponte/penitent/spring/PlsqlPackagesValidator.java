package io.github.rponte.penitent.spring;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.HierarchicalBeanFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.proxy.Views;

/**
 * Validates registered interfaces with {@link PlsqlPackages#validate}, once every singleton exists. A
 * mismatch stops the context, with every interface that does not match in the message.
 *
 * <p>{@link EnablePlsqlPackages#validateOnStartup()} registers one for the interfaces it found; the
 * Spring Boot starter registers {@link #all()}, for every interface of the context: registered by the starter's
 * scan or by an {@code @EnablePlsqlPackages}, or created by hand as a bean, with {@link SpringPlsqlPackages#create},
 * wrapped by Spring's AOP or not (#231). A lazy bean that was not created yet, and a bean of another scope than
 * singleton, are left out: validating them would create them.
 */
public final class PlsqlPackagesValidator implements SmartInitializingSingleton, BeanFactoryAware {

	private static final Log LOG = LogFactory.getLog(PlsqlPackagesValidator.class);

	/** {@code null} means every interface in the context. */
	private final List<String> beanNames;
	private BeanFactory beanFactory;

	PlsqlPackagesValidator(List<String> beanNames) {
		this.beanNames = beanNames == null ? null : List.copyOf(beanNames);
	}

	/** Validates every interface in the context, registered or created by hand, once its singletons exist. */
	public static PlsqlPackagesValidator all() {
		return new PlsqlPackagesValidator(null);
	}

	@Override
	public void setBeanFactory(BeanFactory beanFactory) {
		this.beanFactory = beanFactory;
	}

	@Override
	public void afterSingletonsInstantiated() {
		long start = System.nanoTime();
		Collection<Object> interfaces = beanNames != null
				? beanNames.stream().map(beanFactory::getBean).toList()
				: interfacesInContext();
		List<PlsqlMappingException> errors = new ArrayList<>();
		for (Object proxy : interfaces) {
			try {
				PlsqlPackages.validate(proxy);
			} catch (PlsqlMappingException e) {
				errors.add(e);
			}
		}
		if (errors.size() == 1) {
			throw errors.get(0);
		}
		if (!errors.isEmpty()) {
			PlsqlMappingException all = new PlsqlMappingException(errors.size() + " interfaces do not match the"
					+ " database:\n" + errors.stream().map(PlsqlMappingException::getMessage)
							.collect(Collectors.joining("\n")));
			errors.forEach(all::addSuppressed);
			throw all;
		}
		LOG.info("Validated " + interfaces.size() + " PL/SQL interface(s) against the database in "
				+ (System.nanoTime() - start) / 1_000_000 + " ms");
	}

	/**
	 * The library's proxies among the singletons already created, in this context and its ancestors, each once,
	 * in the order of their names: a scanned interface's, made by its {@link PlsqlPackageFactoryBean}, and one created
	 * by hand. A name without a singleton yet, as a lazy bean's, is skipped rather than created, and so is a bean of
	 * another scope and another library's {@code FactoryBean}.
	 */
	private Collection<Object> interfacesInContext() {
		long start = System.nanoTime();
		int beans = 0;
		Map<Object, Boolean> found = new IdentityHashMap<>();
		List<Object> interfaces = new ArrayList<>();
		BeanFactory factory = beanFactory;
		while (factory != null) {
			// a parent context is the context, not its bean factory
			ConfigurableListableBeanFactory listable = factory instanceof ConfigurableApplicationContext context
					? context.getBeanFactory()
					: factory instanceof ConfigurableListableBeanFactory own ? own : null;
			if (listable != null) {
				String[] names = listable.getBeanNamesForType(Object.class, false, false);
				Arrays.sort(names);
				beans += names.length;
				for (String name : names) {
					if (listable.containsSingleton(name) && ownsObject(listable, name)) {
						Object bean = listable.getBean(name);
						if (Views.isProxy(bean) && found.put(bean, Boolean.TRUE) == null) {
							interfaces.add(bean);
						}
					}
				}
			}
			factory = factory instanceof HierarchicalBeanFactory hierarchical ? hierarchical.getParentBeanFactory() : null;
		}
		if (LOG.isDebugEnabled()) {
			LOG.debug(String.format(Locale.ROOT, "Found %d PL/SQL interface(s) among %d beans in %.2f ms",
					interfaces.size(), beans, (System.nanoTime() - start) / 1e6));
		}
		return interfaces;
	}

	/**
	 * Whether asking for {@code name}'s bean makes nothing new: a bean, or the interface of a
	 * {@link PlsqlPackageFactoryBean}. Another library's {@code FactoryBean} may make its object only when asked for,
	 * which looking for the interfaces must not do.
	 */
	private static boolean ownsObject(ConfigurableListableBeanFactory factory, String name) {
		return !factory.isFactoryBean(name)
				|| factory.getBean(BeanFactory.FACTORY_BEAN_PREFIX + name) instanceof PlsqlPackageFactoryBean;
	}
}
