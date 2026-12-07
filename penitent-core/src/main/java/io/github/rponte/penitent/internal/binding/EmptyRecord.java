package io.github.rponte.penitent.internal.binding;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.List;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.TypeDescription;
import io.github.rponte.penitent.internal.metadata.TypeDescriptions;

/**
 * A RECORD or a {@code %ROWTYPE} of {@code NULL} fields, a RECORD field of it one of them too: what {@code NULL} is for
 * a record in PL/SQL, which "assigns the value {@code NULL} to each of its fields", recursively, and has no record that
 * is {@code NULL} as a whole.
 *
 * <p>Penitent sends one where Java has {@code null} for a RECORD field, or for a RECORD element of a collection (#368).
 * Sent as a {@code null} attribute of the {@code Struct}, the field reached PL/SQL marked null in a way the code cannot
 * see, as {@code IS NULL} does not compile on a record: the code read its fields as {@code NULL} and wrote into them,
 * and whatever it wrote field by field was lost on the way back. A RECORD sent {@code null} at the top does not have
 * it, and goes as before. An OBJECT field stays {@code NULL}, which PL/SQL holds an OBJECT as, and a collection field
 * too.
 */
public final class EmptyRecord {

	private static final String ROWTYPE = "%ROWTYPE";

	/** How deep a type may nest, as in {@link TypeBinding}: well beyond any. */
	private static final int MAX_DEPTH = 32;

	private final CompositeType type;
	/** One per attribute, in Oracle's order: the empty RECORD of a RECORD field, {@code null} for any other. */
	private final EmptyRecord[] fields;

	private EmptyRecord(CompositeType type, EmptyRecord[] fields) {
		this.type = type;
		this.fields = fields;
	}

	/** The empty {@code type}, or {@code null} if it is not a RECORD or a {@code %ROWTYPE}, as an OBJECT. */
	public static EmptyRecord of(TypeDescriptions types, Dictionary dictionary, CompositeType type) {
		return of(types, dictionary, type, 0);
	}

	private static EmptyRecord of(TypeDescriptions types, Dictionary dictionary, CompositeType type, int depth) {
		if (type == null || type.kind() == CompositeType.Kind.OBJECT) {
			return null;
		}
		if (depth > MAX_DEPTH) {
			throw new PlsqlMappingException(type.bindName() + " nests more than " + MAX_DEPTH
					+ " levels deep, as only a type that holds itself would");
		}
		TypeDescription.Composite described = types.composite(type, dictionary);
		List<Dictionary.Attribute> attributes = described.attributes();
		EmptyRecord[] fields = new EmptyRecord[attributes.size()];
		for (Dictionary.Attribute attribute : attributes) {
			fields[attribute.position() - 1] = of(types, dictionary, recordOf(types, dictionary, type, attribute),
					depth + 1);
		}
		return new EmptyRecord(type, fields);
	}

	/**
	 * The RECORD or {@code %ROWTYPE} an attribute is, named as {@link TypeBinding} names it, or {@code null} for any other
	 * type: a scalar, an OBJECT, a collection and a {@code REF}.
	 */
	private static CompositeType recordOf(TypeDescriptions types, Dictionary dictionary, CompositeType holder,
			Dictionary.Attribute attribute) {
		String name = attribute.typeName();
		if (attribute.isRef() || attribute.isXmlType() || name == null) {
			return null;
		}
		String owner = attribute.typeOwner() != null ? attribute.typeOwner() : holder.schema();
		String container = attribute.typePackage();
		if (name.endsWith(ROWTYPE)) {
			// a cursor's %ROWTYPE has its package (#350), a table's has none
			return container != null ? CompositeType.cursorRowtype(owner, container, name)
					: new CompositeType(CompositeType.Kind.ROWTYPE, owner, null,
							name.substring(0, name.length() - ROWTYPE.length()), name);
		}
		if (container == null) {
			return null;
		}
		String typecode = types.typecode(new TypeDescription.TypeName(owner, container, name), dictionary)
				.orElse(null);
		return typecode == null || "COLLECTION".equals(typecode) ? null
				: new CompositeType(CompositeType.Kind.PLSQL_RECORD, owner, container, name, container + "." + name);
	}

	/** The {@code Struct} of it, on {@code connection}. */
	public Struct toStruct(Connection connection) throws SQLException {
		Object[] values = new Object[fields.length];
		for (int i = 0; i < fields.length; i++) {
			values[i] = fields[i] == null ? null : fields[i].toStruct(connection);
		}
		return connection.createStruct(TypeNameIntegration.compositeNameOf(connection, type), values);
	}
}
