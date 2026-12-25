package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code CLOB} or an {@code NCLOB}: a text, which takes a {@code java.sql.Clob} too. */
public final class OracleClob extends Family implements OracleType {

	private static final List<Class<?>> CLOB_TAKES = clobTakes();

	private static List<Class<?>> clobTakes() {
		List<Class<?>> clob = new java.util.ArrayList<>(TEXT_TAKES);
		clob.add(java.sql.Clob.class);
		return List.copyOf(clob);
	}

	OracleClob(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return CLOB_TAKES;
	}

	@Override
	String sentOwn(Class<?> javaType) {
		return isDateTime(javaType) ? Texts.dateToText(declared(), articled(javaType)) : null;
	}

	@Override
	String readOwn(Class<?> javaType) {
		return Texts.textDateRefusal(declared(), javaType, "would be read from its text");
	}

	@Override
	String bothWaysOwn(Class<?> javaType) {
		return Texts.textDateRefusal(declared(), javaType, "would be written into its text and read from it");
	}

	/** A whole number as its text; one with a fraction, or not finite, refused (#199, #570). */
	@Override
	Object sentValue(Object value, Where where) {
		return TextConversions.numberAsText(value, declared(), where);
	}

	/** A text, or a {@code Clob} not the driver's, in a temporary {@code CLOB}, or {@code NCLOB} (#509). */
	@Override
	Object forStruct(Object held, java.sql.Connection connection) throws java.sql.SQLException {
		return TemporaryLobs.forLob(declared().type(), held, connection);
	}

	/** A parameter's value in a temporary LOB, as an attribute's (#509). */
	@Override
	Object lob(Object encoded, java.sql.Connection connection) throws java.sql.SQLException {
		return TemporaryLobs.forLob(declared().type(), encoded, connection);
	}
}
