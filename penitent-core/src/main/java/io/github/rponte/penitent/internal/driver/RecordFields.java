package io.github.rponte.penitent.internal.driver;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.internal.convert.SqlTypes;

/**
 * A RECORD or a {@code %ROWTYPE} where the driver binds no type a package declares, Oracle 11.2 (#452): the routine
 * takes a local variable of its type, which the block fills field by field, one bind for each scalar field, a nested
 * RECORD's fields too, and reads back the same way. An {@code IN OUT} is the input, then the output.
 *
 * <pre>{@code
 * DECLARE penitent_1 OWNER.PKG.REC_T;
 * BEGIN penitent_1."ID" := ?; penitent_1."INNER"."CODE" := ?; penitent_1."FLAG" := (? = 1);
 * ? := OWNER.PKG.F(P => penitent_1); END;
 * }</pre>
 *
 * A {@code BOOLEAN} field goes as {@code 1}, {@code 0} or {@code NULL}, as a parameter's does on 11.2; a field of an
 * OBJECT type goes as the driver's {@code Struct}, which it binds on every version. The value bound is a {@code Struct}
 * the binding made, a {@code LocalStruct} on 11.2, its nested RECORDs {@code Struct}s too; the value read is a
 * {@code Struct} of the same shape, which the binding reads as a driver's. A record has no {@code NULL} in PL/SQL: a
 * {@code null} is sent as a record of {@code NULL} fields.
 *
 * <p>Documented PL/SQL only: a record variable, its fields assigned one by one, as jOOQ does on 11g, and as Oracle
 * checks each field's type and constraints on assignment.
 */
public final class RecordFields implements BlockCarrier {

	/**
	 * A field of the type, with the fields it holds if it is a RECORD: {@code name} as PL/SQL names it, in quotes;
	 * {@code type} its type's name, a RECORD's as a {@code Struct} of it is named, an OBJECT's as the driver binds it;
	 * {@code sqlType} the JDBC type it is bound and registered with; {@code flag} whether it is a {@code BOOLEAN}.
	 */
	public record Field(String name, String type, int sqlType, boolean flag, List<Field> fields) {

		/** A scalar field, or an OBJECT's, which binds as a whole. */
		public static Field scalar(String name, String type, int sqlType, boolean flag) {
			return new Field(name, type, sqlType, flag, null);
		}

		/** A RECORD field, which goes by its own fields. */
		public static Field record(String name, String type, List<Field> fields) {
			return new Field(name, type, Types.STRUCT, false, List.copyOf(fields));
		}

		boolean isRecord() {
			return fields != null;
		}
	}

	private final String type;
	private final String typeName;
	private final List<Field> fields;
	/** The scalar fields, depth first, each with its path and its indexes in the nested attributes. */
	private final List<Leaf> leaves;

	private record Leaf(String path, int[] at, Field field) {
	}

	/**
	 * @param type the type, as PL/SQL declares a variable of it: {@code OWNER.PKG.REC_T} or
	 *        {@code "OWNER".TABLE%ROWTYPE}
	 * @param typeName the name a {@code Struct} of it has, read back
	 * @param fields its fields, in the order of the type
	 */
	public RecordFields(String type, String typeName, List<Field> fields) {
		this.type = type;
		this.typeName = typeName;
		this.fields = List.copyOf(fields);
		List<Leaf> leaves = new ArrayList<>();
		collect(this.fields, "", new int[0], leaves);
		this.leaves = List.copyOf(leaves);
	}

	private static void collect(List<Field> fields, String path, int[] at, List<Leaf> leaves) {
		for (int i = 0; i < fields.size(); i++) {
			Field field = fields.get(i);
			int[] here = java.util.Arrays.copyOf(at, at.length + 1);
			here[at.length] = i;
			if (field.isRecord()) {
				collect(field.fields(), path + "." + field.name(), here, leaves);
			} else {
				leaves.add(new Leaf(path + "." + field.name(), here, field));
			}
		}
	}

	@Override
	public String variableType() {
		return type;
	}

	@Override
	public int binds() {
		return leaves.size();
	}

	@Override
	public String input(String variable) {
		StringBuilder sql = new StringBuilder();
		for (Leaf leaf : leaves) {
			if (!sql.isEmpty()) {
				sql.append(' ');
			}
			sql.append(variable).append(leaf.path()).append(" := ").append(leaf.field().flag() ? "(? = 1)" : "?")
					.append(';');
		}
		return sql.toString();
	}

	@Override
	public String output(String variable) {
		StringBuilder sql = new StringBuilder();
		for (Leaf leaf : leaves) {
			if (!sql.isEmpty()) {
				sql.append(' ');
			}
			String field = variable + leaf.path();
			sql.append("? := ").append(leaf.field().flag()
					? "CASE WHEN " + field + " THEN 1 WHEN NOT " + field + " THEN 0 END"
					: field).append(';');
		}
		return sql.toString();
	}

	/** Binds {@code value}, a {@code Struct} of the type, field by field from {@code position}. */
	@Override
	public void bind(CallableStatement statement, int position, Object value) throws SQLException {
		for (int i = 0; i < leaves.size(); i++) {
			Leaf leaf = leaves.get(i);
			Object held = valueAt((Struct) value, leaf.at());
			if (held == null) {
				bindNull(statement, position + i, leaf.field());
			} else if (leaf.field().flag()) {
				statement.setObject(position + i, flag(held), Types.NUMERIC);
			} else if (leaf.field().sqlType() == Types.STRUCT) {
				statement.setObject(position + i, held);
			} else if (isBinaryFloatingPoint(leaf.field().sqlType())) {
				// through the driver's own methods: driver 19 refuses setObject with the type's code (#733)
				SqlTypes.setBinaryFloatingPoint(statement, position + i, binaryNumber(held),
						leaf.field().sqlType() == SqlTypes.BINARY_FLOAT ? "BINARY_FLOAT" : "BINARY_DOUBLE");
			} else {
				statement.setObject(position + i, held, leaf.field().sqlType());
			}
		}
	}

	private static boolean isBinaryFloatingPoint(int sqlType) {
		return sqlType == SqlTypes.BINARY_FLOAT || sqlType == SqlTypes.BINARY_DOUBLE;
	}

	/** A {@code BINARY_FLOAT} or {@code BINARY_DOUBLE} field's value: a Java number, or the driver's own type. */
	private static Number binaryNumber(Object held) throws SQLException {
		if (held instanceof oracle.sql.BINARY_DOUBLE d) {
			return d.doubleValue();
		}
		if (held instanceof oracle.sql.BINARY_FLOAT f) {
			return f.floatValue();
		}
		if (held instanceof oracle.sql.NUMBER n) {
			return n.bigDecimalValue();
		}
		return (Number) held;
	}

	private static boolean isDateTime(int sqlType) {
		return sqlType == Types.DATE || sqlType == Types.TIMESTAMP || sqlType == SqlTypes.TIMESTAMPTZ
				|| sqlType == SqlTypes.TIMESTAMPLTZ;
	}

	/** A {@code BOOLEAN} field's value as a number: the binding holds it as one already, or as a {@code Boolean}. */
	private static Object flag(Object held) {
		return held instanceof Boolean b ? (b ? java.math.BigDecimal.ONE : java.math.BigDecimal.ZERO) : held;
	}

	private static Object valueAt(Struct struct, int[] at) throws SQLException {
		Object held = struct;
		for (int index : at) {
			if (held == null) {
				return null;
			}
			held = ((Struct) held).getAttributes()[index];
		}
		return held;
	}

	/** A record of {@code NULL} fields, which is what PL/SQL has for a {@code NULL} one. */
	@Override
	public void bindNull(CallableStatement statement, int position) throws SQLException {
		for (int i = 0; i < leaves.size(); i++) {
			bindNull(statement, position + i, leaves.get(i).field());
		}
	}

	private static void bindNull(CallableStatement statement, int position, Field field) throws SQLException {
		if (field.flag()) {
			statement.setNull(position, Types.NUMERIC);
		} else if (field.sqlType() == Types.STRUCT) {
			statement.setNull(position, Types.STRUCT, field.type());
		} else {
			statement.setNull(position, field.sqlType());
		}
	}

	@Override
	public void registerOut(CallableStatement statement, int position) throws SQLException {
		for (int i = 0; i < leaves.size(); i++) {
			Field field = leaves.get(i).field();
			if (field.flag()) {
				statement.registerOutParameter(position + i, Types.NUMERIC);
			} else if (field.sqlType() == Types.STRUCT) {
				statement.registerOutParameter(position + i, Types.STRUCT, field.type());
			} else {
				statement.registerOutParameter(position + i, field.sqlType());
			}
		}
	}

	/**
	 * The record handed back from {@code position}, as a {@code LocalStruct} of the type, nested RECORDs too: the
	 * binding reads it as it reads a driver's {@code Struct}.
	 */
	public Struct read(CallableStatement statement, int position) throws SQLException {
		Object[] values = new Object[leaves.size()];
		oracle.jdbc.OracleCallableStatement oracle = null;
		for (int i = 0; i < leaves.size(); i++) {
			if (isDateTime(leaves.get(i).field().sqlType())) {
				// as the driver's own type, as a Struct's attribute is read: getObject would give a Timestamp, through
				// the JVM's time zone, which loses a year before Christ and an hour its zone skips, and the region
				oracle = oracle != null ? oracle : statement.unwrap(oracle.jdbc.OracleCallableStatement.class);
				values[i] = oracle.getOracleObject(position + i);
				values[i] = statement.wasNull() ? null : values[i];
			} else {
				values[i] = statement.getObject(position + i);
			}
		}
		int[] next = { 0 };
		return build(typeName, fields, values, next);
	}

	private static Struct build(String typeName, List<Field> fields, Object[] values, int[] next) {
		Object[] attributes = new Object[fields.size()];
		for (int i = 0; i < fields.size(); i++) {
			Field field = fields.get(i);
			attributes[i] = field.isRecord() ? build(field.type(), field.fields(), values, next)
					: values[next[0]++];
		}
		return new io.github.rponte.penitent.internal.binding.LocalStruct(typeName, attributes);
	}
}
