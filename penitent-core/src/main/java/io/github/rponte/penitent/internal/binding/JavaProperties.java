package io.github.rponte.penitent.internal.binding;

import java.lang.annotation.Annotation;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.ScalarCodec;

/**
 * The properties of a Java type, indexed by the Oracle names they accept.
 *
 * <p>It lives in its own file because it has two clients with different sources of truth:
 * {@link TypeBinding}, which matches against the dictionary, and {@link CursorBinding}, which
 * matches against the {@code ResultSetMetaData}. The Java side of the operation is the same for
 * both.
 *
 * <p>It supports {@code record} and JavaBean. The distinction is not a whim: the entities of this
 * project are mutable beans with builders, and requiring records would couple "use the new API" to
 * "convert everything to records", two refactorings that are better kept apart. A library that only
 * accepted records would also be hostile to adoption, because almost all real code has beans.
 */
public final class JavaProperties {

	private JavaProperties() {
	}

	interface JavaProperty {
		String name();

		Class<?> type();

		/** The {@code T} of {@code List<T>} or {@code T[]}; null when it is neither. */
		Class<?> elementType();

		/** The declared type with its type arguments, such as {@code Map<String, Object>}. */
		java.lang.reflect.Type genericType();

		Method reader();

		Method writer();

		<A extends Annotation> A annotation(Class<A> type);
	}

	/**
	 * Whether a Java type is mapped attribute by attribute, as a {@code record} or a JavaBean: not a
	 * scalar, a collection, an array or a type of the platform or of the driver, which go as they are.
	 */
	public static boolean isComposite(Class<?> type) {
		if (type.isRecord()) {
			return true;
		}
		String name = type.getName();
		return !ScalarCodec.isScalar(type) && !type.isArray() && !type.isInterface()
				&& !java.util.Collection.class.isAssignableFrom(type) && !Map.class.isAssignableFrom(type)
				&& !name.startsWith("java.") && !name.startsWith("javax.") && !name.startsWith("oracle.");
	}

	/** Java name and Oracle name, reduced to the same form: no underscores, upper case. */
	static String key(String name) {
		return name.replace("_", "").toUpperCase(Locale.ROOT);
	}

	static Map<String, JavaProperty> of(Class<?> javaType) {
		return javaType.isRecord() ? ofRecord(javaType) : ofBean(javaType);
	}

	/**
	 * A {@code @PlsqlAttr} can list several names, so the property is registered under all of them,
	 * and two owners for the same name is an error, not a silent tie-break.
	 */
	private static void register(Map<String, JavaProperty> byName, Class<?> javaType, String[] oracleNames,
			JavaProperty property) {

		for (String oracleName : oracleNames) {
			JavaProperty previous = byName.put(key(oracleName), property);
			if (previous != null && !previous.name().equals(property.name())) {
				throw new PlsqlMappingException(javaType.getSimpleName() + ": " + previous.name() + " and "
						+ property.name() + " claim the same Oracle name (" + oracleName + ")");
			}
		}
	}

	private static String[] oracleNamesOf(PlsqlAttr named, String fallback) {
		return named != null && named.value().length > 0 ? named.value() : new String[] { fallback };
	}

	private static Map<String, JavaProperty> ofRecord(Class<?> javaType) {
		Map<String, JavaProperty> byName = new LinkedHashMap<>();
		for (RecordComponent component : javaType.getRecordComponents()) {
			JavaProperty property = new JavaProperty() {
				@Override
				public String name() {
					return component.getName();
				}

				@Override
				public Class<?> type() {
					return component.getType();
				}

				@Override
				public Class<?> elementType() {
					return elementClassOf(component.getGenericType(), component.getType());
				}

				@Override
				public java.lang.reflect.Type genericType() {
					return component.getGenericType();
				}

				@Override
				public Method reader() {
					return component.getAccessor();
				}

				@Override
				public Method writer() {
					return null; // a record is written through its canonical constructor
				}

				@Override
				public <A extends Annotation> A annotation(Class<A> type) {
					return component.getAnnotation(type);
				}
			};
			if (isTransient(javaType, component.getName(), component.getAnnotation(PlsqlTransient.class),
					component.getAnnotation(PlsqlAttr.class))) {
				continue;
			}
			register(byName, javaType, oracleNamesOf(component.getAnnotation(PlsqlAttr.class),
					component.getName()), property);
		}
		return byName;
	}

	private static Map<String, JavaProperty> ofBean(Class<?> javaType) {
		Map<String, JavaProperty> byName = new LinkedHashMap<>();
		Map<String, List<Method>> readers = new LinkedHashMap<>();
		for (Method method : javaType.getMethods()) {
			String propertyName = propertyNameOf(method);
			if (propertyName != null) {
				List<Method> named = readers.computeIfAbsent(propertyName, k -> new ArrayList<>());
				// a method seen twice, as a bridge method that getMethods returns next to its override, has the same
				// name and is not a second reader: the later one counts, as it did before twins were told apart
				named.removeIf(m -> m.getName().equals(method.getName()));
				named.add(method);
			}
		}
		for (Map.Entry<String, List<Method>> entry : readers.entrySet()) {
			String propertyName = entry.getKey();
			Method method = readerOf(javaType, propertyName, entry.getValue());
			if (method == null) {
				continue;
			}
			Method writer = writerFor(javaType, propertyName, method.getReturnType());
			JavaProperty property = new JavaProperty() {
				@Override
				public String name() {
					return propertyName;
				}

				@Override
				public Class<?> type() {
					return method.getReturnType();
				}

				@Override
				public Class<?> elementType() {
					return elementClassOf(method.getGenericReturnType(), method.getReturnType());
				}

				@Override
				public java.lang.reflect.Type genericType() {
					return method.getGenericReturnType();
				}

				@Override
				public Method reader() {
					return method;
				}

				@Override
				public Method writer() {
					return writer;
				}

				@Override
				public <A extends Annotation> A annotation(Class<A> type) {
					return annotationOf(javaType, method, writer, propertyName, type);
				}
			};
			requireOnePlace(javaType, propertyName, method, writer);
			if (isTransient(javaType, propertyName,
					annotationOf(javaType, method, writer, propertyName, PlsqlTransient.class),
					annotationOf(javaType, method, writer, propertyName, PlsqlAttr.class))) {
				continue;
			}
			register(byName, javaType,
					oracleNamesOf(annotationOf(javaType, method, writer, propertyName, PlsqlAttr.class),
							propertyName),
					property);
		}
		requireAnnotatedFieldsToBeProperties(javaType, readers.keySet());
		return byName;
	}

	/**
	 * Fails if an annotation of Penitent's is in more than one place of the property, the getter, the setter or the
	 * field, even when they agree (#189): which one counts would be a rule of the library's, and two that disagree
	 * would map the property otherwise than one of them says, without a word. One place, the field preferably.
	 */
	private static void requireOnePlace(Class<?> javaType, String propertyName, Method reader, Method writer) {
		Field field = fieldOf(javaType, propertyName);
		Map<Class<? extends Annotation>, List<String>> places = new LinkedHashMap<>();
		for (AnnotatedElement place : new AnnotatedElement[] { field, reader, writer }) {
			if (place == null) {
				continue;
			}
			for (Annotation annotation : place.getAnnotations()) {
				if (isPenitents(annotation)) {
					places.computeIfAbsent(annotation.annotationType(), k -> new ArrayList<>()).add(placeName(place));
				}
			}
		}
		places.forEach((type, where) -> {
			if (where.size() > 1) {
				throw new PlsqlMappingException(javaType.getSimpleName() + "." + propertyName + " declares @"
						+ type.getSimpleName() + " in more than one place: " + String.join(" and ", where)
						+ "; keep it in one, the field preferably");
			}
		});
	}

	/**
	 * Fails if a field carries an annotation of Penitent's, but is no property: no getter reads it by its name, as a
	 * field {@code rua} behind {@code getStreet()} (#189). Penitent finds a property's field by the property's name,
	 * so the annotation would be ignored, without a word.
	 */
	private static void requireAnnotatedFieldsToBeProperties(Class<?> javaType, java.util.Set<String> properties) {
		for (Class<?> type = javaType; type != null && type != Object.class; type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) || properties.contains(field.getName())) {
					continue;
				}
				for (Annotation annotation : field.getAnnotations()) {
					if (isPenitents(annotation)) {
						throw new PlsqlMappingException(javaType.getSimpleName() + "." + field.getName()
								+ " carries @" + annotation.annotationType().getSimpleName() + ", but is no property:"
								+ " Penitent reads a property through its getter, and finds its field by the"
								+ " property's name, which no getter of " + javaType.getSimpleName() + " has. Name"
								+ " the field as its property, or annotate the getter");
					}
				}
			}
		}
	}

	/**
	 * Whether the property is the application's own, {@link PlsqlTransient}: left out of the properties, so that
	 * nothing reads or writes it. Together with {@link PlsqlAttr}, which names its attribute, it is a contradiction.
	 */
	private static boolean isTransient(Class<?> javaType, String propertyName, PlsqlTransient marked, PlsqlAttr named) {
		if (marked != null && named != null) {
			throw transientAndNamed(javaType, propertyName);
		}
		return marked != null;
	}

	private static PlsqlMappingException transientAndNamed(Class<?> javaType, String propertyName) {
		return new PlsqlMappingException(javaType.getSimpleName() + "." + propertyName + " is @PlsqlTransient,"
				+ " which says it has no attribute in the database, and @PlsqlAttr, which names one: keep one");
	}

	/**
	 * The names of the properties of {@code properties} that {@code claimed}, the names of the properties bound to
	 * an attribute or a column, leaves out (#189): each property once, though it may be registered under several
	 * Oracle names.
	 */
	static List<String> unclaimed(Map<String, JavaProperty> properties, java.util.Set<String> claimed) {
		return properties.values().stream().map(JavaProperty::name).distinct().filter(n -> !claimed.contains(n))
				.sorted().toList();
	}

	private static boolean isPenitents(Annotation annotation) {
		return annotation.annotationType().getPackageName().equals(PlsqlAttr.class.getPackageName());
	}

	private static String placeName(AnnotatedElement place) {
		return place instanceof Field field ? "the field " + field.getName() : ((Method) place).getName() + "()";
	}

	/** The field named {@code propertyName}, declared by {@code javaType} or a superclass; or {@code null}. */
	private static Field fieldOf(Class<?> javaType, String propertyName) {
		for (Class<?> type = javaType; type != null && type != Object.class; type = type.getSuperclass()) {
			try {
				return type.getDeclaredField(propertyName);
			} catch (NoSuchFieldException e) {
				// not in this class: its superclass
			}
		}
		return null;
	}

	/**
	 * The reader of the property, or {@code null} when the whole property is the application's own. With one reader,
	 * that one. {@code isX()} and {@code getX()} both read {@code x}, and may answer differently, as a {@code boolean}
	 * and a {@code Boolean} that is null: the library does not pick one, and, as Hibernate does, leaves out the reader
	 * marked {@link PlsqlTransient} on itself (#198). Both marked, or the mark on the field or a setter, which belong
	 * to the property and not to one reader, the whole property is left out; neither, the class is refused.
	 */
	private static Method readerOf(Class<?> javaType, String propertyName, List<Method> readers) {
		if (readers.size() == 1) {
			return readers.get(0);
		}
		List<Method> marked = readers.stream().filter(r -> r.isAnnotationPresent(PlsqlTransient.class)).toList();
		for (Method reader : marked) {
			for (Annotation annotation : reader.getAnnotations()) {
				if (isPenitents(annotation) && annotation.annotationType() != PlsqlTransient.class) {
					throw new PlsqlMappingException(javaType.getSimpleName() + "." + reader.getName() + "() is"
							+ " @PlsqlTransient, which leaves it out, and @" + annotation.annotationType().getSimpleName()
							+ ", which only a reader that maps uses: keep one");
				}
			}
		}
		List<AnnotatedElement> propertyMarks = new ArrayList<>();
		Field field = fieldOf(javaType, propertyName);
		List<AnnotatedElement> propertyPlaces = new ArrayList<>();
		propertyPlaces.add(field);
		for (Method reader : readers) {
			propertyPlaces.add(writerFor(javaType, propertyName, reader.getReturnType()));
		}
		for (AnnotatedElement place : propertyPlaces) {
			if (place != null && place.isAnnotationPresent(PlsqlTransient.class) && !propertyMarks.contains(place)) {
				propertyMarks.add(place);
			}
		}
		if (!propertyMarks.isEmpty() && !marked.isEmpty()) {
			List<String> where = new ArrayList<>();
			propertyMarks.forEach(place -> where.add(placeName(place)));
			marked.forEach(reader -> where.add(placeName(reader)));
			throw new PlsqlMappingException(javaType.getSimpleName() + "." + propertyName + " declares @PlsqlTransient"
					+ " in more than one place: " + String.join(" and ", where) + "; on a reader, it leaves that"
					+ " reader out, and on the field or the setter, the whole property: keep one");
		}
		if (!propertyMarks.isEmpty() || marked.size() == readers.size()) {
			propertyPlaces.addAll(readers);
			for (AnnotatedElement place : propertyPlaces) {
				if (place != null && place.isAnnotationPresent(PlsqlAttr.class)) {
					throw transientAndNamed(javaType, propertyName);
				}
			}
			return null;
		}
		List<Method> unmarked = readers.stream().filter(r -> !marked.contains(r)).toList();
		if (unmarked.size() > 1) {
			String[] names = unmarked.stream().map(Method::getName).sorted().toArray(String[]::new);
			throw new PlsqlMappingException(javaType.getSimpleName() + ": " + names[0] + "() and " + names[1]
					+ "() both read the property " + propertyName + ", and may answer differently; mark the one that"
					+ " does not map @PlsqlTransient, keep one of them, or map the type with a record or another"
					+ " class");
		}
		return unmarked.get(0);
	}

	private static String propertyNameOf(Method method) {
		if (method.getParameterCount() != 0 || method.getDeclaringClass() == Object.class) {
			return null;
		}
		String name = method.getName();
		if (name.startsWith("get") && name.length() > 3) {
			return Character.toLowerCase(name.charAt(3)) + name.substring(4);
		}
		if (name.startsWith("is") && name.length() > 2
				&& (method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class)) {
			return Character.toLowerCase(name.charAt(2)) + name.substring(3);
		}
		return null;
	}

	private static Method writerFor(Class<?> javaType, String propertyName, Class<?> propertyType) {
		String setter = "set" + Character.toUpperCase(propertyName.charAt(0)) + propertyName.substring(1);
		try {
			return javaType.getMethod(setter, propertyType);
		} catch (NoSuchMethodException e) {
			return null; // read-only: fine for writing to the database; reading into it fails in instantiate
		}
	}

	/**
	 * The annotation may be on the getter, the setter or the field, a superclass's too; in one of them only, which
	 * {@link #requireOnePlace} makes sure of.
	 */
	static <A extends Annotation> A annotationOf(Class<?> javaType, Method reader, Method writer,
			String propertyName, Class<A> annotationType) {
		for (AccessibleObject candidate : new AccessibleObject[] { reader, writer }) {
			if (candidate != null && candidate.isAnnotationPresent(annotationType)) {
				return candidate.getAnnotation(annotationType);
			}
		}
		Field field = fieldOf(javaType, propertyName);
		return field == null ? null : field.getAnnotation(annotationType);
	}

	/**
	 * The element type, as declared in Java. The dictionary knows the element's Oracle type, but not
	 * which class it should land in, and a raw {@code List} does not say.
	 */
	static Class<?> elementClassOf(Type generic, Class<?> raw) {
		if (raw.isArray()) {
			return raw.getComponentType();
		}
		if (generic instanceof ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 1
				&& parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
			return element;
		}
		return null;
	}

	static Constructor<?> canonicalConstructor(Class<?> javaType) {
		Class<?>[] parameters = java.util.Arrays.stream(javaType.getRecordComponents())
				.map(RecordComponent::getType)
				.toArray(Class<?>[]::new);
		try {
			return javaType.getDeclaredConstructor(parameters);
		} catch (NoSuchMethodException e) {
			throw new PlsqlMappingException("could not find the canonical constructor of " + javaType.getName());
		}
	}

	/** Instantiates and populates, through the record's canonical constructor or the bean's setters. */
	static Object instantiate(Class<?> javaType, Constructor<?> recordConstructor,
			List<? extends Assignment> assignments) {

		if (javaType.isRecord()) {
			RecordComponent[] components = javaType.getRecordComponents();
			Object[] arguments = new Object[components.length];
			for (Assignment assignment : assignments) {
				arguments[indexOfComponent(components, assignment.javaName())] = assignment.value();
			}
			// a component nothing is read into, a @PlsqlTransient one, gets a primitive's default rather than null
			for (int i = 0; i < components.length; i++) {
				Class<?> type = components[i].getType();
				if (arguments[i] == null && type.isPrimitive()) {
					arguments[i] = java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(type, 1), 0);
				}
			}
			try {
				recordConstructor.setAccessible(true);
				return recordConstructor.newInstance(arguments);
			} catch (ReflectiveOperationException e) {
				throw new PlsqlMappingException("failed to construct " + javaType.getName() + ": " + e.getMessage());
			}
		}

		try {
			Object instance = javaType.getDeclaredConstructor().newInstance();
			for (Assignment assignment : assignments) {
				if (assignment.writer() == null) {
					throw noSetter(javaType, assignment.javaName());
				}
				assignment.writer().invoke(instance, assignment.value());
			}
			return instance;
		} catch (NoSuchMethodException e) {
			throw new PlsqlMappingException(javaType.getName()
					+ " needs a no-arg constructor to be read from the database, or must be a record");
		} catch (ReflectiveOperationException e) {
			throw new PlsqlMappingException("failed to populate " + javaType.getName() + ": " + e.getMessage());
		}
	}

	/** An already decoded value, with the Java target it belongs to. */
	/**
	 * The property has no setter that takes what its getter returns. A setter of another type, as a
	 * {@code setActive(boolean)} next to a {@code Boolean getActive()}, is named, so that it is not taken for missing.
	 */
	private static PlsqlMappingException noSetter(Class<?> javaType, String propertyName) {
		String setter = "set" + Character.toUpperCase(propertyName.charAt(0)) + propertyName.substring(1);
		List<String> others = java.util.Arrays.stream(javaType.getMethods())
				.filter(m -> m.getName().equals(setter) && m.getParameterCount() == 1)
				.map(m -> setter + "(" + m.getParameterTypes()[0].getSimpleName() + ")").sorted().toList();
		if (others.isEmpty()) {
			return new PlsqlMappingException(javaType.getSimpleName() + "." + propertyName
					+ " has no setter, and the value read from the database would be discarded");
		}
		return new PlsqlMappingException(javaType.getSimpleName() + "." + propertyName + " has no setter that takes"
				+ " what its getter returns, " + JavaProperties.readerTypeName(javaType, propertyName) + ", and the"
				+ " value read from the database would be discarded: " + String.join(" and ", others)
				+ " takes another type");
	}

	private static String readerTypeName(Class<?> javaType, String propertyName) {
		return ofBean(javaType).values().stream().filter(p -> p.name().equals(propertyName)).findFirst()
				.map(p -> p.type().getSimpleName()).orElse("?");
	}

	interface Assignment {
		String javaName();

		Method writer();

		Object value();
	}

	record SimpleAssignment(String javaName, Method writer, Object value) implements Assignment {
	}

	static List<Assignment> assignments() {
		return new ArrayList<>();
	}

	private static int indexOfComponent(RecordComponent[] components, String name) {
		for (int i = 0; i < components.length; i++) {
			if (components[i].getName().equals(name)) {
				return i;
			}
		}
		throw new PlsqlMappingException("component " + name + " disappeared from the record");
	}
}
