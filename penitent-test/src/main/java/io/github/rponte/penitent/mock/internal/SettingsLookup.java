package io.github.rponte.penitent.mock.internal;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

import io.github.rponte.penitent.PlsqlSettings;

/**
 * Where {@code mocks.mock(Class)} finds the settings of the application's proxy of an interface, for mocks that know
 * the application: those {@code @EnablePlsqlMocks} makes, which look in Spring's context (#395). Other mocks have no
 * such place, and take the defaults, as a proxy created without settings does.
 */
public final class SettingsLookup {

	/** By the mocks, compared by identity, and weak: mocks no longer used go away with their lookup. */
	private static final Map<Object, Function<Class<?>, PlsqlSettings>> LOOKUPS = Collections
			.synchronizedMap(new WeakHashMap<>());

	private SettingsLookup() {
	}

	/** {@code lookup} gives the settings of the application's proxy of an interface, for {@code mocks}. */
	public static void register(Object mocks, Function<Class<?>, PlsqlSettings> lookup) {
		LOOKUPS.put(mocks, lookup);
	}

	/** The settings of the application's proxy of {@code type}, as the lookup of {@code mocks} finds them. */
	public static PlsqlSettings of(Object mocks, Class<?> type) {
		Function<Class<?>, PlsqlSettings> lookup = LOOKUPS.get(mocks);
		return lookup == null ? PlsqlSettings.defaults() : lookup.apply(type);
	}
}
