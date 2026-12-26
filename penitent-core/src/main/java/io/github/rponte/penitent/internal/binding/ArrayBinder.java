package io.github.rponte.penitent.internal.binding;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.dialect.Session;

/**
 * Writes a collection's elements, the one walk of every path that writes a collection (#614): a parameter's, a return
 * value's, a stub's, a block's and an attribute's. Made once per collection and kept, with its element's writer picked
 * from the element's description, a scalar, a composite or another collection, and not asked again for each element.
 * What a path does its own way, how it frames a refusal, how it writes a composite element, the form of a boolean, is
 * given as it is made.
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

	public ArrayBinder(CollectionType type, Where.Elements where, Element element, boolean booleans,
			Function<PlsqlBoolean, UnaryOperator<Object>> encodingOf, Function<Object, RuntimeException> notACollection) {
		this.type = type;
		this.bindName = type.bindName();
		this.where = where;
		this.element = element;
		this.booleans = booleans;
		this.encodingOf = encodingOf;
		this.notACollection = notACollection;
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
		if (!asOutput && booleans) {
			session.driver().requireBooleanElementsSent(null, bindName);
		}
		Object[] elements = elementsOf(value);
		if (elements == null) {
			throw notACollection.apply(value);
		}
		Object[] encoded = new Object[elements.length];
		UnaryOperator<Object> encoding = encodingOf.apply(literals);
		for (int i = 0; i < elements.length; i++) {
			encoded[i] = element.write(elements[i], i, where, literals, encoding, session, connection, asOutput);
		}
		return OracleArrays.create(connection, TypeNameIntegration.collectionNameOf(connection, bindName), encoded);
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
