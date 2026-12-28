package io.github.rponte.penitent.internal.convert;

import io.github.rponte.penitent.PlsqlBoolean;

/**
 * An Oracle collection type, with the name JDBC addresses it by and the one element it holds (#611): a scalar's
 * {@link OracleScalar}, a {@link CompositeType}, or another collection.
 *
 * <p>The last one is what makes a collection of collections work: {@code MATRIX_T AS TABLE OF
 * NAME_LIST_T} is a {@code List<List<String>>}, and each inner level is an {@code Array} of its own,
 * with its own name. The name of the element is in the dictionary, as for a composite element.
 *
 * <p>A scalar element is the Oracle type the dictionary spells, such as {@code TIMESTAMP(6) WITH LOCAL TIME ZONE},
 * with its precision and scale, what a value is sent by (#199). Most scalars cross without it, but a
 * {@code TIMESTAMP WITH LOCAL TIME ZONE} element is built by the library, because driver 19 builds it without
 * the value's offset: see {@code OracleTimeZoneCodec}.
 *
 * @param elementTypeName its element's type name as the dictionary lists it, a composite's or a collection's too, as
 *        {@code TIMESTAMP(6) WITH TIME ZONE} or {@code POINT_T}
 * @param indexBy its {@code INDEX BY}, as {@code PLS_INTEGER}, or {@code null} for a {@code TABLE OF} or a
 *        {@code VARRAY}
 * @param scalarType a scalar element's type, resolved once, with the description: a call asks it (#582); {@code null}
 *        for a collection of composites or of collections
 * @param inPackage whether it is declared in a package, which the driver describes through the database's
 *        {@code DBMS_PICKLER}, and cannot when the element is a type evolved by {@code ALTER TYPE} (#653)
 */
public record CollectionType(String bindName, OracleTypeDescription element, String elementTypeName, String indexBy,
		OracleType scalarType, boolean inPackage) implements OracleTypeDescription {

	public CollectionType(String bindName, OracleTypeDescription element, String elementTypeName, String indexBy) {
		this(bindName, element, elementTypeName, indexBy, false);
	}

	/** A collection of {@code element}, declared in a package if {@code inPackage}. */
	public CollectionType(String bindName, OracleTypeDescription element, String elementTypeName, String indexBy,
			boolean inPackage) {
		this(bindName, element, elementTypeName, indexBy,
				element instanceof OracleScalar scalar ? OracleType.of(scalar) : null, inPackage);
	}

	/**
	 * Whether it is declared in a package and holds a type of a schema, an OBJECT or a collection, which may have been
	 * evolved by {@code ALTER TYPE}, as a collection is when its element is, by {@code CASCADE}: the driver cannot
	 * describe such a collection (#653).
	 */
	public boolean holdsSchemaTypeInPackage() {
		if (!inPackage) {
			return false;
		}
		CompositeType composite = compositeElement();
		if (composite != null) {
			return composite.kind() == CompositeType.Kind.OBJECT;
		}
		return collectionElement() != null && !collectionElement().inPackage();
	}

	/** A {@code TABLE OF} the scalar {@code element}, the name the dictionary lists it by its own. */
	public CollectionType(String bindName, OracleScalar element) {
		this(bindName, element, element.type(), null);
	}

	/** The composite it holds, or {@code null}. */
	public CompositeType compositeElement() {
		return element instanceof CompositeType composite ? composite : null;
	}

	/** The collection it holds, or {@code null}. */
	public CollectionType collectionElement() {
		return element instanceof CollectionType collection ? collection : null;
	}

	/** The scalar it holds, or {@code null}. */
	public OracleScalar scalar() {
		return element instanceof OracleScalar scalar ? scalar : null;
	}

	/** The scalar it holds as the dictionary spells it, or {@code null}. */
	public String scalarElement() {
		return element instanceof OracleScalar scalar ? scalar.type() : null;
	}

	public boolean holdsScalars() {
		return !(element instanceof CompositeType) && !(element instanceof CollectionType);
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
