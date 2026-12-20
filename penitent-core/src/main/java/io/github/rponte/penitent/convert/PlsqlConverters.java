package io.github.rponte.penitent.convert;

import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.DeclaredTypes;
import io.github.rponte.penitent.internal.convert.ScalarCodec;

/**
 * The converters of an interface, one per Java type: they apply everywhere the type appears, unless
 * {@link PlsqlConvert} says otherwise.
 */
public final class PlsqlConverters {

	private static final PlsqlConverters NONE = new PlsqlConverters(Map.of());

	static {
		ConverterLookup.install(new ConverterLookup.Access() {

			@Override
			public PlsqlConverters none() {
				return NONE;
			}

			@Override
			public AppliedConverter find(PlsqlConverters converters, PlsqlConvert annotation, Class<?> declared,
					Class<?> element, String where) {
				return converters.find(annotation, declared, element, where);
			}

			@Override
			public java.util.Set<Class<?>> javaTypes(PlsqlConverters converters) {
				return converters.byJavaType.keySet();
			}
		});
	}

	private final Map<Class<?>, Typed> byJavaType;
	private final Map<Class<?>, Typed> annotated = new ConcurrentHashMap<>();

	private PlsqlConverters(Map<Class<?>, Typed> byJavaType) {
		this.byJavaType = byJavaType;
	}

	static PlsqlConverters none() {
		return NONE;
	}

	public static PlsqlConverters of(PlsqlConverter<?, ?>... converters) {
		Map<Class<?>, Typed> byJavaType = new HashMap<>();
		for (int i = 0; i < converters.length; i++) {
			PlsqlConverter<?, ?> converter = java.util.Objects.requireNonNull(converters[i],
					"the converter at position " + (i + 1) + " of PlsqlConverters.of is null");
			Typed typed = typedOf(converter);
			Typed other = byJavaType.put(typed.javaType(), typed);
			if (other != null) {
				// one converter per Java type, so that which one applies never depends on the order (#206)
				throw new PlsqlMappingException("PlsqlConverters.of has two converters for "
						+ typed.javaType().getSimpleName() + ", " + describe(other) + " and " + describe(typed)
						+ ": keep one, or add the other with PlsqlConverters.with, which replaces the converter of the"
						+ " same type");
			}
		}
		return new PlsqlConverters(Map.copyOf(byJavaType));
	}

	/**
	 * These converters plus {@code overrides}; for the same Java type, the one in {@code overrides}
	 * wins. Useful to add an interface's converters to the global ones in {@code PlsqlSettings}.
	 */
	public PlsqlConverters with(PlsqlConverters overrides) {
		Map<Class<?>, Typed> merged = new HashMap<>(byJavaType);
		merged.putAll(overrides.byJavaType);
		return new PlsqlConverters(Map.copyOf(merged));
	}

	/** The Java types converted, for messages and logs. */
	@Override
	public String toString() {
		return byJavaType.keySet().stream().map(Class::getSimpleName).sorted().toList().toString();
	}

	/**
	 * The converter for a value declared as {@code declared}, or {@code null} if there is none.
	 *
	 * @param element the {@code T} of a {@code List<T>} or {@code T[]}, or {@code null}
	 * @param where how to refer to this point in an error message
	 */
	AppliedConverter find(PlsqlConvert annotation, Class<?> declared, Class<?> element, String where) {
		if (declared == null) {
			return null; // an untyped PlsqlOut, which has its own message
		}
		if (annotation != null) {
			Typed typed = annotated.computeIfAbsent(annotation.value(), PlsqlConverters::instantiate);
			if (typed.javaType() == wrapper(declared)) {
				return new AppliedConverter(typed.converter(), declared, typed.databaseType(), false);
			}
			if (element != null && typed.javaType() == wrapper(element)) {
				return new AppliedConverter(typed.converter(), element, typed.databaseType(), true);
			}
			throw new PlsqlMappingException(where + ": " + annotation.value().getSimpleName() + " converts "
					+ typed.javaType().getSimpleName() + ", but the value is " + declared.getSimpleName());
		}
		Typed typed = byJavaType.get(wrapper(declared));
		if (typed != null) {
			return new AppliedConverter(typed.converter(), declared, typed.databaseType(), false);
		}
		typed = element == null ? null : byJavaType.get(wrapper(element));
		return typed == null ? null : new AppliedConverter(typed.converter(), element, typed.databaseType(), true);
	}

	private static Typed instantiate(Class<?> converterClass) {
		try {
			Constructor<?> constructor = converterClass.getDeclaredConstructor();
			constructor.setAccessible(true);
			return typedOf((PlsqlConverter<?, ?>) constructor.newInstance());
		} catch (ReflectiveOperationException e) {
			throw new PlsqlMappingException(converterClass.getSimpleName()
					+ " needs a no-arg constructor: " + e, e);
		}
	}

	private static Typed typedOf(PlsqlConverter<?, ?> converter) {
		Typed typed;
		if (converter instanceof DeclaredTypes declared) {
			typed = new Typed(cast(converter), declared.javaType(), declared.databaseType());
		} else {
			Type[] arguments = argumentsOf(converter.getClass());
			if (arguments == null) {
				throw new PlsqlMappingException(converter.getClass().getName() + " must declare its types, as in"
						+ " implements PlsqlConverter<TaxId, String>; or use PlsqlConverter.of");
			}
			typed = new Typed(cast(converter), classOf(arguments[0], converter), classOf(arguments[1], converter));
		}
		// Object says nothing of the value (#441): as D, the value crossed as the driver took and gave it, a
		// java.sql.Date for a DATE; as J, the interface would declare Object, and the converter cast whatever came
		if (typed.databaseType() == Object.class) {
			throw new PlsqlMappingException(nameOf(typed) + " converts it to an Object, which says nothing of the Oracle"
					+ " type it is: D must be the type the value has in Oracle, as String for a VARCHAR2, BigDecimal for a"
					+ " NUMBER or LocalDateTime for a DATE, not Object");
		}
		if (typed.javaType() == Object.class) {
			throw new PlsqlMappingException(nameOf(typed) + " converts an Object, which says nothing of the value: J must"
					+ " be the type the methods declare, a class, a record or an interface of the application's, not"
					+ " Object");
		}
		// D is what Penitent carries to the Oracle type; one it does not carry failed with the driver's error (#206)
		Class<?> d = typed.databaseType();
		if (!ScalarCodec.isCarried(d) && d != Map.class && d != java.util.List.class) {
			throw new PlsqlMappingException(nameOf(typed) + " converts it to " + articled(d.getSimpleName())
					+ ", which is not a type Penitent carries: D must be one, as String for a VARCHAR2, BigDecimal for"
					+ " a NUMBER or LocalDate for a DATE, or a Map or a List for a JSON");
		}
		return typed;
	}

	/** As a message names a converter: its class, or its types when a factory made it. */
	private static String nameOf(Typed typed) {
		Class<?> type = typed.converter().getClass();
		return type.getName().startsWith("io.github.rponte.penitent.internal.") || type == PlsqlEnumCodeConverter.class
				? "the converter of " + typed.javaType().getSimpleName()
				: typed.converter().getClass().getSimpleName();
	}

	private static String describe(Typed typed) {
		return nameOf(typed) + (nameOf(typed).startsWith("the converter of ") ? " to "
				+ typed.databaseType().getSimpleName() : "");
	}

	private static String articled(String name) {
		return ("AEIOU".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
	}

	/** The types of {@code PlsqlConverter<J, D>}, on the class itself or on one it inherits from. */
	private static Type[] argumentsOf(Class<?> type) {
		if (type == null) {
			return null;
		}
		for (Type generic : type.getGenericInterfaces()) {
			if (generic instanceof ParameterizedType parameterized
					&& parameterized.getRawType() == PlsqlConverter.class) {
				return parameterized.getActualTypeArguments();
			}
		}
		return argumentsOf(type.getSuperclass());
	}

	private static Class<?> classOf(Type type, PlsqlConverter<?, ?> converter) {
		if (type instanceof Class<?> declared) {
			return declared;
		}
		if (type instanceof ParameterizedType parameterized) {
			return (Class<?>) parameterized.getRawType();
		}
		throw new PlsqlMappingException(converter.getClass().getName() + " must declare its types, without"
				+ " type variables; or use PlsqlConverter.of");
	}

	@SuppressWarnings("unchecked")
	private static PlsqlConverter<Object, Object> cast(PlsqlConverter<?, ?> converter) {
		return (PlsqlConverter<Object, Object>) converter;
	}

	private static Class<?> wrapper(Class<?> type) {
		return type.isPrimitive() ? java.lang.invoke.MethodType.methodType(type).wrap().returnType() : type;
	}

	private record Typed(PlsqlConverter<Object, Object> converter, Class<?> javaType, Class<?> databaseType) {
	}
}
