package io.github.rponte.penitent.internal.binding;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.DatabaseCharset;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.dialect.Session;

/**
 * Writes and reads a collection's elements, the one walk of every path that writes or reads a collection (#614, #624):
 * a parameter's, a return value's, a stub's, a block's and an attribute's. Made once and kept, with its element's
 * writer and reader picked from the element's description, a scalar, a composite or another collection, and not asked
 * again for each element. What a path does its own way, how it frames a refusal, how it writes or reads a composite
 * element, the form of a boolean, the Java type it reads into, is given as it is made. A binder that only reads, as a
 * routine's output is read, is made for the Java side that reads it: see {@link Held}.
 */
public final class ArrayBinder {

	/**
	 * How an element is written, {@code null} included, at {@code index}, from 0, of {@code where}: picked once, as the
	 * binder is made.
	 */
	@FunctionalInterface
	public interface Element {
		Object write(Object element, int index, Where.Elements where, PlsqlBoolean literals,
				UnaryOperator<Object> encoding, Session session, Connection connection, boolean asOutput)
				throws SQLException;
	}

	/** How an element the driver gave, {@code null} included, is read into Java: picked once, as the binder is made. */
	@FunctionalInterface
	public interface ElementReader {
		Object read(Object element, Connection connection) throws SQLException;
	}

	/** A refusal of the value at {@code index} alone, framed with where the collection is. */
	@FunctionalInterface
	public interface Framing {
		RuntimeException frame(ScalarCodec.ConversionException refusal, int index);
	}

	private final CollectionType type;
	private final String bindName;
	private final Where.Elements where;
	private final Element element;
	/** Whether its elements are {@code BOOLEAN}, which drivers before 23 send wrong (#224). */
	private final boolean booleans;
	/** This path's form of an element's boolean, for the call's literals. */
	private final Function<PlsqlBoolean, UnaryOperator<Object>> encodingOf;
	/** The refusal of a value that is neither an array nor a {@code Collection}. */
	private final Function<Object, RuntimeException> notACollection;
	/** How an element is read, or {@code null} for a binder that only writes. */
	private final ElementReader reader;
	/** The component of the Java array the elements are read into, or {@code null} for a {@code List}. */
	private final Class<?> asArrayOf;

	public ArrayBinder(CollectionType type, Where.Elements where, Element element, boolean booleans,
			Function<PlsqlBoolean, UnaryOperator<Object>> encodingOf, Function<Object, RuntimeException> notACollection) {
		this(type, where, element, booleans, encodingOf, notACollection, null, null);
	}

	private ArrayBinder(CollectionType type, Where.Elements where, Element element, boolean booleans,
			Function<PlsqlBoolean, UnaryOperator<Object>> encodingOf, Function<Object, RuntimeException> notACollection,
			ElementReader reader, Class<?> asArrayOf) {
		this.reader = reader;
		this.asArrayOf = asArrayOf;
		this.type = type;
		this.bindName = type.bindName();
		this.where = where;
		this.element = element;
		this.booleans = booleans;
		this.encodingOf = encodingOf;
		this.notACollection = notACollection;
	}

	/** A binder of {@code type} that only reads, each element by {@code reader}, into a {@code List}, or an array of
	 * {@code asArrayOf} if it is not {@code null}. */
	public static ArrayBinder forReading(CollectionType type, ElementReader reader, Class<?> asArrayOf) {
		return new ArrayBinder(type, null, null, false, null, null, reader, asArrayOf);
	}

	/** This binder, which also reads, each element by {@code reader}, into a {@code List}, or an array of
	 * {@code asArrayOf} if it is not {@code null}. */
	public ArrayBinder reading(ElementReader reader, Class<?> asArrayOf) {
		return new ArrayBinder(type, where, element, booleans, encodingOf, notACollection, reader, asArrayOf);
	}

	/** The collection it writes. */
	public CollectionType type() {
		return type;
	}

	/** Whether its elements are {@code BOOLEAN}. */
	public boolean booleans() {
		return booleans;
	}

	/**
	 * {@code value}, an array or a {@code Collection}, as the driver takes the collection: each element written by its
	 * writer. Sent, a collection of {@code BOOLEAN} is refused by a driver before 23 (#224); written as a routine's
	 * output, as a stub's value, it is not sent (#558).
	 */
	public Object write(Object value, PlsqlBoolean literals, Session session, Connection connection, boolean asOutput)
			throws SQLException {
		if (element == null) {
			throw new IllegalStateException("a binder made to read " + bindName + " does not write it");
		}
		// a type a package declares, an INDEX BY's too, held in Java where the driver binds none, Oracle 11.2, and sent
		// through lists the driver binds by the call's block (#452, #679)
		boolean listed = type.inPackage() && !session.driver().bindsPackageTypes();
		boolean byText = type.indexBy() != null && type.indexBy().contains("CHAR");
		if (byText && !listed) {
			return byText(value, literals, session, connection, asOutput);
		}
		if (byText) {
			java.util.Map<?, ?> map = textKeyed(value, session);
			Object[] encoded = new Object[map.size()];
			UnaryOperator<Object> encoding = encodingOf.apply(literals);
			int i = 0;
			for (Object held : map.values()) {
				encoded[i] = element.write(held, i, where, literals, encoding, session, connection, asOutput);
				i++;
			}
			return new LocalArray(bindName, encoded, map.keySet().toArray());
		}
		// held in lists, which send a BOOLEAN as a number, whatever the driver (#452)
		if (!asOutput && booleans && !listed) {
			session.driver().requireBooleanElementsSent(null, bindName);
		}
		java.util.Map<?, ?> keyed = type.indexBy() != null && value instanceof java.util.Map<?, ?> map ? map : null;
		Object[] elements = keyed != null ? keyed.values().toArray() : elementsOf(value);
		if (elements == null) {
			throw notACollection.apply(value);
		}
		Object[] encoded = new Object[elements.length];
		UnaryOperator<Object> encoding = encodingOf.apply(literals);
		for (int i = 0; i < elements.length; i++) {
			encoded[i] = element.write(elements[i], i, where, literals, encoding, session, connection, asOutput);
		}
		if (listed && type.indexBy() == null) {
			return new LocalArray(bindName, encoded);
		}
		if (listed) {
			// an INDEX BY PLS_INTEGER at its keys: a Map's, which the caller checked, or a List's and an array's from 1,
			// as the driver takes them where it binds the type (#679)
			Object[] keys = keyed != null ? keyed.keySet().toArray() : new Object[encoded.length];
			for (int i = 0; keyed == null && i < keys.length; i++) {
				keys[i] = i + 1;
			}
			return new LocalArray(bindName, encoded, keys);
		}
		String name = TypeNameIntegration.collectionNameOf(connection, bindName);
		if (type.indexBy() == null) {
			return OracleArrays.create(connection, name, encoded);
		}
		// an INDEX BY at its keys, which the driver takes from a Map, an Integer's, or else numbers from 0: a Map's
		// keys, which the caller checked, or a List's and an array's from 1, as a TABLE OF is numbered (#227, #643)
		java.util.Map<Integer, Object> atKeys = new java.util.LinkedHashMap<>(elements.length * 2);
		java.util.Iterator<?> keys = keyed == null ? null : keyed.keySet().iterator();
		for (int i = 0; i < encoded.length; i++) {
			atKeys.put(keys == null ? i + 1 : (Integer) keys.next(), encoded[i]);
		}
		return OracleArrays.create(connection, name, atKeys);
	}

	/**
	 * {@code value}, a {@code Map<String, V>}, as an {@code INDEX BY VARCHAR2} crosses (#227, phase 3a): its keys and
	 * its values, each written by the element's writer, in two {@code DBMS_SQL} tables, numbered from 1 in the Map's
	 * order, which the block puts back at their keys. A {@code BOOLEAN} goes as a number, so no driver's refusal of a
	 * {@code TABLE OF BOOLEAN} sent applies. A key that is not a {@code String}, {@code null} included, is refused, and
	 * one the database's character set cannot hold, which would reach the routine as another key (#460).
	 */
	private Object byText(Object value, PlsqlBoolean literals, Session session, Connection connection,
			boolean asOutput) throws SQLException {
		java.util.Map<?, ?> map = textKeyed(value, session);
		io.github.rponte.penitent.internal.driver.IndexByText.Values values =
				io.github.rponte.penitent.internal.driver.IndexByText.Values.of(type.scalar());
		java.util.Map<Integer, Object> keys = new java.util.LinkedHashMap<>(map.size() * 2);
		java.util.Map<Integer, Object> held = new java.util.LinkedHashMap<>(map.size() * 2);
		UnaryOperator<Object> encoding = encodingOf.apply(literals);
		int i = 0;
		for (java.util.Map.Entry<?, ?> entry : map.entrySet()) {
			String key = (String) entry.getKey();
			Object encoded = element.write(entry.getValue(), i, where, literals, encoding, session, connection,
					asOutput);
			keys.put(i + 1, key);
			held.put(i + 1, values.toTable(encoded));
			i++;
		}
		return new io.github.rponte.penitent.internal.driver.IndexByText.Sent(
				OracleArrays.create(connection, io.github.rponte.penitent.internal.driver.IndexByText.KEYS, keys),
				OracleArrays.create(connection, values.table(), held), value, type.bindName(), values);
	}

	/**
	 * {@code value} as an {@code INDEX BY VARCHAR2} takes it: a {@code Map} of {@code String} keys, each one the
	 * database's character set holds, which would otherwise reach the routine as another key (#227, #460).
	 */
	private java.util.Map<?, ?> textKeyed(Object value, Session session) {
		String what = "it is " + type.bindName() + ", INDEX BY " + type.indexBy();
		if (!(value instanceof java.util.Map<?, ?> map)) {
			throw new ScalarCodec.ConversionException(what + ", whose keys are its data, and"
					+ " is sent as a " + (value == null ? "null" : value.getClass().getSimpleName())
					+ ": declare Map<String, V>");
		}
		for (Object key : map.keySet()) {
			if (!(key instanceof String text)) {
				throw new ScalarCodec.ConversionException(what + ", and the Map has "
						+ (key == null ? "a null key" : "a key of " + key.getClass().getSimpleName())
						+ ", which it cannot hold: give each value a String key");
			}
			try {
				DatabaseCharset.requireHeld(text, null, new Where.Named("the key '" + text + "'"), session);
			} catch (PlsqlMappingException e) {
				// framed with the argument, by the path that sends it
				throw new ScalarCodec.ConversionException(e.getMessage(), e);
			}
		}
		return map;
	}

	/**
	 * The elements the driver gave, {@code raw}, as Java reads them: each by its reader, into a {@code List}, or the
	 * array Java declares.
	 */
	public Object read(Object[] raw, Connection connection) throws SQLException {
		if (reader == null) {
			throw new IllegalStateException("a binder made to write " + bindName + " does not read it");
		}
		List<Object> read = new ArrayList<>(raw.length);
		for (Object element : raw) {
			read.add(reader.read(element, connection));
		}
		if (asArrayOf == null) {
			return read;
		}
		Object array = java.lang.reflect.Array.newInstance(asArrayOf, read.size());
		for (int i = 0; i < read.size(); i++) {
			java.lang.reflect.Array.set(array, i, read.get(i));
		}
		return array;
	}

	/**
	 * The binder a plan's slot reads its collection with, kept with the slot (#624): the slot holds the Java side, the
	 * element's type, its converter and its {@code @PlsqlBoolean}, and the collection comes with each call. Made on the
	 * first read and kept; made again only for another collection, as one described again, or a block's type resolved
	 * in another session's schema. Nothing is looked up by a key on a call.
	 */
	public static final class Held {

		private volatile ArrayBinder binder;

		/** The binder kept for {@code type}, or {@code null} if none is, or the one kept is for another collection. */
		public ArrayBinder of(CollectionType type) {
			ArrayBinder kept = binder;
			return kept != null && kept.type == type ? kept : null;
		}

		/** Keeps {@code made}, made for its collection, and returns it. */
		public ArrayBinder keep(ArrayBinder made) {
			binder = made;
			return made;
		}
	}

	/** {@code value}'s elements, if it is an array or a {@code Collection}; {@code null} if it is neither. */
	public static Object[] elementsOf(Object value) {
		if (value instanceof Object[] array) {
			return array;
		}
		if (value instanceof Collection<?> collection) {
			return collection.toArray();
		}
		if (value.getClass().isArray()) {
			int length = java.lang.reflect.Array.getLength(value);
			Object[] boxed = new Object[length];
			for (int i = 0; i < length; i++) {
				boxed[i] = java.lang.reflect.Array.get(value, i);
			}
			return boxed;
		}
		return null;
	}

	/**
	 * A scalar element, by its type (#586, #608): {@code null} as it is; any other sent, encoded in the path's form of
	 * a boolean, checked as encoded, then a local time zone's bytes or a temporary LOB, as the type needs. A refusal of
	 * the value alone is framed by {@code framing}.
	 */
	public static Element scalar(OracleType type, Framing framing) {
		return (element, index, where, literals, encoding, session, connection, asOutput) -> element == null ? null
				: written(type, element, index, where, encoding, session, connection, framing);
	}

	/** {@code element}, not {@code null}, written by {@code type}, a refusal of its value framed by {@code framing}. */
	public static Object written(OracleType type, Object element, int index, Where.Elements where,
			UnaryOperator<Object> encoding, Session session, Connection connection, Framing framing)
			throws SQLException {
		try {
			return type.toStructOrArray(element, where, index, encoding, session, connection);
		} catch (ScalarCodec.ConversionException e) {
			throw framing.frame(e, index);
		}
	}

	/**
	 * An element that is itself a collection, {@code inner}, written one level down: {@code null} as it is; a Java
	 * element that is neither a {@code List} nor an array refused, as an element of {@code bindName}.
	 */
	public static Element collection(ArrayBinder inner, String bindName) {
		return (element, index, where, literals, encoding, session, connection, asOutput) -> {
			if (element == null) {
				return null;
			}
			if (!(element instanceof Collection<?>) && !element.getClass().isArray()) {
				throw new PlsqlMappingException("an element of " + bindName + " is a collection (" + inner.bindName
						+ "), but the Java element is " + element.getClass().getName() + "; send a List or an array");
			}
			return inner.write(element, literals, session, connection, asOutput);
		};
	}
}
