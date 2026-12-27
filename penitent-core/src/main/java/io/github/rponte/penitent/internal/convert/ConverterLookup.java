package io.github.rponte.penitent.internal.convert;

import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverters;

/**
 * How the internals find the converter for a point without the API offering the lookup:
 * {@link PlsqlConverters} installs its own here when its class is initialized.
 */
public final class ConverterLookup {

	/** What {@link PlsqlConverters} lends to the internals. */
	public interface Access {

		PlsqlConverters none();

		AppliedConverter find(PlsqlConverters converters, PlsqlConvert annotation, Class<?> declared,
				Class<?> element, String where);

		java.util.Set<Class<?>> javaTypes(PlsqlConverters converters);
	}

	private static volatile Access access;

	private ConverterLookup() {
	}

	/** Called once, by {@link PlsqlConverters}. */
	public static void install(Access installed) {
		if (access != null) {
			throw new IllegalStateException("the converter lookup is already installed");
		}
		access = installed;
	}

	/** No converter at all, shared by every interface created without them. */
	public static PlsqlConverters none() {
		return access().none();
	}

	/**
	 * The converter for a value declared as {@code declared}, or {@code null} if there is none.
	 *
	 * @param element the {@code T} of a {@code List<T>} or {@code T[]}, or {@code null}
	 * @param where how to refer to this point in an error message
	 */
	public static AppliedConverter find(PlsqlConverters converters, PlsqlConvert annotation, Class<?> declared,
			Class<?> element, String where) {
		return access().find(converters, annotation, declared, element, where);
	}

	/**
	 * Why no converter applies to {@code declared}, a {@code List} or an array of collections, or {@code null} if it is
	 * not one, or none converts its innermost element (#612): a converter applies to a scalar value, or to the elements
	 * of a collection of scalars. The way out named: the innermost element as the converter's database type, which
	 * Java then converts. {@code annotation}'s converter is the one, or else one of {@code converters} for the innermost
	 * element.
	 */
	public static String nestedRefusal(PlsqlConverters converters, PlsqlConvert annotation,
			java.lang.reflect.Type declared) {
		java.lang.reflect.Type element = elementOf(declared);
		if (element == null || !isCollection(element)) {
			return null;
		}
		java.lang.reflect.Type innermost = element;
		while (isCollection(innermost) && elementOf(innermost) != null) {
			innermost = elementOf(innermost);
		}
		if (!(innermost instanceof Class<?> innermostClass)) {
			return null;
		}
		AppliedConverter applied;
		try {
			applied = find(converters, annotation, innermostClass, null, "");
		} catch (RuntimeException e) {
			// a converter of another type, which the lookup refuses as it did
			return null;
		}
		if (applied == null) {
			return null;
		}
		return "a converter of " + innermostClass.getSimpleName() + " applies to a scalar value, or to the elements of a"
				+ " collection of scalars, not to the innermost elements of a collection of collections; declare "
				+ shown(declared, applied.databaseType()) + ", the converter's database type, and convert in Java";
	}

	/** {@code declared}, by its simple names, with {@code innermost} in place of its innermost element. */
	private static String shown(java.lang.reflect.Type declared, Class<?> innermost) {
		if (!isCollection(declared) || elementOf(declared) == null) {
			return innermost.getSimpleName();
		}
		String inner = shown(elementOf(declared), innermost);
		if (declared instanceof java.lang.reflect.ParameterizedType parameterized) {
			return ((Class<?>) parameterized.getRawType()).getSimpleName() + "<" + inner + ">";
		}
		return inner + "[]";
	}

	/** The {@code T} of a {@code List<T>}, a {@code T[]} or a generic array, or {@code null}. */
	private static java.lang.reflect.Type elementOf(java.lang.reflect.Type type) {
		if (type instanceof Class<?> c) {
			return c.getComponentType();
		}
		if (type instanceof java.lang.reflect.GenericArrayType array) {
			return array.getGenericComponentType();
		}
		if (type instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 1) {
			return parameterized.getActualTypeArguments()[0];
		}
		return null;
	}

	/** A {@code Collection} or an array, which a {@code byte[]}, a RAW's value, is not. */
	private static boolean isCollection(java.lang.reflect.Type type) {
		Class<?> raw = type instanceof java.lang.reflect.ParameterizedType parameterized
				? (Class<?>) parameterized.getRawType()
				: type instanceof Class<?> c ? c : null;
		return type instanceof java.lang.reflect.GenericArrayType
				|| raw != null && (java.util.Collection.class.isAssignableFrom(raw) || raw.isArray() && raw != byte[].class);
	}

	/** The Java types {@code converters} converts, for a message that names one of a supertype or a subtype (#206). */
	public static java.util.Set<Class<?>> javaTypes(PlsqlConverters converters) {
		return access().javaTypes(converters);
	}

	/** {@link #none()} may come before anything has initialized {@link PlsqlConverters}. */
	private static Access access() {
		if (access == null) {
			try {
				Class.forName(PlsqlConverters.class.getName(), true, PlsqlConverters.class.getClassLoader());
			} catch (ClassNotFoundException e) {
				throw new IllegalStateException(e);
			}
		}
		return access;
	}
}
