package io.github.rponte.penitent.json;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.ScalarCodec;

/**
 * A JSON document, as a value: a method takes or returns it where the document is JSON, and reads it in the form it
 * needs, {@link #text()}, {@link #map()}, {@link #list()} or {@link #value()}.
 *
 * <pre>{@code
 * PlsqlJson order(long id);
 *
 * PlsqlJson doc = orders.order(42);
 * doc.text();   // the JSON text, as the database gave it
 * doc.map();    // Map<String, Object>, for an object
 * }</pre>
 *
 * <p><b>Where it binds.</b> The type says that the content is JSON, with no annotation:
 * <ul>
 * <li>in a routine, the dictionary says the Oracle type. Oracle's {@code JSON}, from 21c on, takes the document
 * natively, or through the call's own conversion with driver 19; a {@code VARCHAR2} or a {@code CLOB}, as JSON lives on
 * 19c, takes its text, and the text read back is checked as JSON. Given overloads for {@code JSON} and
 * {@code VARCHAR2}, it picks {@code JSON};</li>
 * <li>in a {@code @PlsqlBlock}, which has no dictionary, it is always Oracle's {@code JSON}, as a {@code boolean} is
 * {@code BOOLEAN}. Where that type does not cross, on a 19c database or with driver 19, it is refused before the call:
 * a {@code String} carries the text there, which the block converts itself;</li>
 * <li>a cursor's column, {@code JSON}, {@code VARCHAR2} or {@code CLOB}, and the database type of a converter, as
 * {@code PlsqlConverter<Order, PlsqlJson>}.</li>
 * </ul>
 *
 * <p><b>SQL {@code NULL}</b> is a Java {@code null}, never a {@code PlsqlJson}. The JSON {@code null} is a document,
 * whose {@link #value()} is {@code null}.
 *
 * <p><b>Equality</b> is by the document, not by the text: key order and whitespace do not count, and numbers compare
 * by value, {@code 24.90} equal to {@code 24.9}. Oracle's {@code JSON} type keeps a document, not its text, so a
 * document sent and read back is equal to itself. An array's order counts, as do a value's type and a key's presence.
 *
 * <p>Inside a document, as in a routine's {@code Map}, an object is a {@code LinkedHashMap}, an array an
 * {@code ArrayList}, a number a {@code BigDecimal}, and {@code true} and {@code false} a {@code Boolean}. The text is
 * read and written with the driver's own JSON API, {@code oracle.sql.json}, with no other dependency.
 */
public final class PlsqlJson {

	private final String text;

	/** The document with its numbers stripped of trailing zeros, for equality; read once, when first compared. */
	private volatile Object normalized;

	private PlsqlJson(String text) {
		this.text = text;
	}

	/**
	 * The document of a JSON text, checked at once, strictly, as the library checks one it sends: the JSON
	 * specification's syntax, no key twice in an object, no number beyond the range of Oracle's {@code NUMBER}.
	 *
	 * @throws NullPointerException for {@code null}: SQL {@code NULL} is a Java {@code null}, not a document
	 * @throws IllegalArgumentException for a text that is not JSON, saying where
	 */
	public static PlsqlJson of(String text) {
		Objects.requireNonNull(text, "a null text is SQL NULL, which is a Java null, not a PlsqlJson;"
				+ " for the JSON null, use PlsqlJson.of(\"null\")");
		try {
			JsonCodec.requireValid(text);
		} catch (ScalarCodec.ConversionException e) {
			throw new IllegalArgumentException(e.getMessage(), e);
		}
		return new PlsqlJson(text);
	}

	/**
	 * The document of an object, written as JSON text: {@code String} keys, and values JSON has a form for, a
	 * {@code String}, a {@code Number}, a {@code Boolean}, a {@code Map}, a {@code List} or {@code null}.
	 *
	 * @throws IllegalArgumentException for a value JSON has no form for, saying where it is
	 */
	public static PlsqlJson of(Map<String, ?> object) {
		return written(Objects.requireNonNull(object, "object"));
	}

	/**
	 * The document of an array, written as JSON text, with the elements {@link #of(Map)} takes as values.
	 *
	 * @throws IllegalArgumentException for an element JSON has no form for, saying where it is
	 */
	public static PlsqlJson of(List<?> array) {
		return written(Objects.requireNonNull(array, "array"));
	}

	private static PlsqlJson written(Object document) {
		try {
			return new PlsqlJson(JsonCodec.text(document));
		} catch (ScalarCodec.ConversionException e) {
			throw new IllegalArgumentException(e.getMessage(), e);
		}
	}

	/** The JSON text: as given to {@link #of(String)}, as written by the other {@code of}, or as the database gave it. */
	public String text() {
		return text;
	}

	/**
	 * The document, an object, as a new {@code Map} on each call, which the caller may change.
	 *
	 * @throws IllegalStateException if the document is not an object, pointing at the method that reads it
	 */
	@SuppressWarnings("unchecked")
	public Map<String, Object> map() {
		Object document = value();
		if (!(document instanceof Map)) {
			throw new IllegalStateException(notOf("an object", "map()", document));
		}
		return (Map<String, Object>) document;
	}

	/**
	 * The document, an array, as a new {@code List} on each call, which the caller may change.
	 *
	 * @throws IllegalStateException if the document is not an array, pointing at the method that reads it
	 */
	@SuppressWarnings("unchecked")
	public List<Object> list() {
		Object document = value();
		if (!(document instanceof List)) {
			throw new IllegalStateException(notOf("an array", "list()", document));
		}
		return (List<Object>) document;
	}

	/**
	 * The document, whatever it is, as a new value on each call: a {@code Map} for an object, a {@code List} for an
	 * array, a {@code String}, a {@code BigDecimal} or a {@code Boolean} for a scalar, and {@code null} for the JSON
	 * {@code null}.
	 */
	public Object value() {
		return JsonCodec.document(text);
	}

	/**
	 * The document as {@code type}, for a caller that knows its form, a scalar at the top above all, with the rules a
	 * routine's return value follows:
	 * <ul>
	 * <li>a number as {@code BigDecimal}, {@code BigInteger}, {@code Long}, {@code Integer}, {@code Short},
	 * {@code Byte}, {@code Double} or {@code Float}, or their primitives, converted exactly: {@code 42.5} as an
	 * {@code Integer} is refused, never rounded;</li>
	 * <li>{@code true} and {@code false} as {@code Boolean} or {@code boolean};</li>
	 * <li>a JSON string as {@code String}, its value, without the quotes. The document's text is {@link #text()};</li>
	 * <li>an object as {@code Map}, an array as {@code List}, as {@link #map()} and {@link #list()} give them;</li>
	 * <li>anything as {@code Object}, as {@link #value()} gives it.</li>
	 * </ul>
	 * The JSON {@code null} is {@code null}, but for a primitive, which cannot hold it.
	 *
	 * @throws IllegalArgumentException for a type a JSON document holds nothing of, such as a {@code LocalDate}, whose
	 *         text JSON keeps as a string
	 * @throws IllegalStateException if the document is not of that form, or a number the type does not hold exactly,
	 *         saying what the document is and what reads it
	 */
	@SuppressWarnings("unchecked")
	public <T> T value(Class<T> type) {
		Objects.requireNonNull(type, "type");
		Class<?> wrapped = type.isPrimitive() ? java.lang.invoke.MethodType.methodType(type).wrap().returnType() : type;
		if (!READABLE.contains(wrapped)) {
			throw new IllegalArgumentException("value(Class) reads Map, List, String, Boolean, a number type or Object,"
					+ " not " + type.getName() + ", of which a JSON document holds nothing: a date, or anything else JSON"
					+ " keeps as text, is a JSON string, which value(String.class) reads");
		}
		Object document = value();
		if (wrapped == Object.class) {
			return (T) document;
		}
		if (document == null) {
			if (type.isPrimitive()) {
				throw new IllegalStateException("the document is the JSON null, which " + type.getName()
						+ " does not hold: ask for " + wrapped.getSimpleName());
			}
			return null;
		}
		Class<?> form = document instanceof Map ? Map.class : document instanceof List ? List.class
				: document instanceof BigDecimal ? Number.class : document.getClass();
		boolean fits = form == Number.class ? Number.class.isAssignableFrom(wrapped) : form == wrapped;
		if (!fits) {
			throw new IllegalStateException("the document is " + kindOf(document) + ", which " + wrapped.getSimpleName()
					+ " does not hold: read it with " + typedReaderOf(document)
					+ (wrapped == String.class ? ", or its text with text()" : ""));
		}
		if (form != Number.class || wrapped == BigDecimal.class) {
			return (T) document;
		}
		try {
			return (T) ScalarCodec.decode(document, wrapped, null, null);
		} catch (ScalarCodec.ConversionException e) {
			throw new IllegalStateException("the document is the JSON number " + ((BigDecimal) document).toPlainString()
					+ ", which " + wrapped.getSimpleName() + " does not hold exactly: read it with value(BigDecimal.class),"
					+ " or as a type that holds it", e);
		}
	}

	/** The types {@link #value(Class)} reads, a primitive as its wrapper. */
	private static final java.util.Set<Class<?>> READABLE = java.util.Set.of(Object.class, Map.class, List.class,
			String.class, Boolean.class, BigDecimal.class, java.math.BigInteger.class, Long.class, Integer.class,
			Short.class, Byte.class, Double.class, Float.class);

	private static String typedReaderOf(Object document) {
		if (document instanceof Map || document instanceof List) {
			return readerOf(document);
		}
		if (document instanceof BigDecimal) {
			return "value(BigDecimal.class), or another number type";
		}
		return "value(" + document.getClass().getSimpleName() + ".class)";
	}

	private static String notOf(String expected, String method, Object document) {
		return "the document is " + kindOf(document) + ", not " + expected + ", which " + method + " reads: read it with "
				+ readerOf(document);
	}

	private static String kindOf(Object document) {
		if (document instanceof Map) {
			return "a JSON object";
		}
		if (document instanceof List) {
			return "a JSON array";
		}
		if (document instanceof String) {
			return "a JSON string";
		}
		if (document instanceof BigDecimal) {
			return "a JSON number";
		}
		if (document instanceof Boolean) {
			return "a JSON boolean";
		}
		return "the JSON null";
	}

	private static String readerOf(Object document) {
		return document instanceof Map ? "map()" : document instanceof List ? "list()" : "value()";
	}

	private Object normalized() {
		Object result = normalized;
		if (result == null) {
			result = normalize(value());
			normalized = result == null ? NULL : result;
		}
		return result == NULL ? null : result;
	}

	/** The JSON null, normalized: {@code normalized} is {@code null} only before it is read. */
	private static final Object NULL = new Object();

	private static Object normalize(Object value) {
		if (value instanceof Map<?, ?> map) {
			Map<Object, Object> normal = new LinkedHashMap<>();
			map.forEach((key, element) -> normal.put(key, normalize(element)));
			return normal;
		}
		if (value instanceof List<?> list) {
			List<Object> normal = new ArrayList<>(list.size());
			list.forEach(element -> normal.add(normalize(element)));
			return normal;
		}
		if (value instanceof BigDecimal number) {
			return number.signum() == 0 ? BigDecimal.ZERO : number.stripTrailingZeros();
		}
		return value;
	}

	/** Equal to another {@code PlsqlJson} of the same document: see the class's description. */
	@Override
	public boolean equals(Object other) {
		return this == other
				|| other instanceof PlsqlJson json && Objects.equals(normalized(), json.normalized());
	}

	@Override
	public int hashCode() {
		return Objects.hashCode(normalized());
	}

	/** The JSON text. */
	@Override
	public String toString() {
		return text;
	}
}
