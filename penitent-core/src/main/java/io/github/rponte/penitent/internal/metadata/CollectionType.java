package io.github.rponte.penitent.internal.metadata;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleType;

/**
 * An Oracle collection type, with the name JDBC addresses it by and what it holds: scalars (both
 * elements null), a composite type, or another collection.
 *
 * <p>The last one is what makes a collection of collections work: {@code MATRIX_T AS TABLE OF
 * NAME_LIST_T} is a {@code List<List<String>>}, and each inner level is an {@code Array} of its own,
 * with its own name. The name of the element is in the dictionary, as for a composite element.
 *
 * <p>{@code scalarElement} is the Oracle type of a scalar element, as the dictionary spells it, such as
 * {@code TIMESTAMP(6) WITH LOCAL TIME ZONE}, and null otherwise. Most scalars cross without it, but a
 * {@code TIMESTAMP WITH LOCAL TIME ZONE} element is built by the library, because driver 19 builds it without
 * the value's offset: see {@code OracleTimeZoneCodec}.
 */
public record CollectionType(String bindName, CompositeType compositeElement, CollectionType collectionElement,
		String scalarElement, OracleScalar scalar, OracleType scalarType) {

	/** {@code scalarType}: the type of {@code scalar}, resolved once, with the description: a call asks it (#582). */
	public CollectionType(String bindName, CompositeType compositeElement, CollectionType collectionElement,
			String scalarElement, OracleScalar scalar) {
		this(bindName, compositeElement, collectionElement, scalarElement, scalar,
				scalar == null ? null : OracleType.of(scalar));
	}

	/** {@code scalar}: a scalar element's type with its precision and scale, what a value is sent by (#199). */
	public CollectionType(String bindName, CompositeType compositeElement, CollectionType collectionElement,
			String scalarElement) {
		this(bindName, compositeElement, collectionElement, scalarElement,
				scalarElement == null ? null : OracleScalar.of(scalarElement));
	}

	public boolean holdsScalars() {
		return compositeElement == null && collectionElement == null;
	}

	@Override
	public String toString() {
		return bindName;
	}

	/** The collection that holds the scalars or the composites, past any collection of collections. */
	public CollectionType innermost() {
		CollectionType innermost = this;
		while (innermost.collectionElement() != null) {
			innermost = innermost.collectionElement();
		}
		return innermost;
	}

	/**
	 * How a boolean crosses an element of this collection, one of scalars, by the element's type and {@code literals},
	 * the point's (#457); {@code null} for one of composites or of collections, whose own elements decide.
	 */
	public BooleanStrategy flagOf(PlsqlBoolean literals) {
		return scalar() == null ? null : BooleanStrategy.of(scalar(), literals);
	}

	/** Whether its innermost collection holds {@code BOOLEAN}s. */
	public boolean holdsBooleans() {
		CollectionType innermost = innermost();
		return innermost.scalar() != null && innermost.scalar().isBoolean();
	}
}
