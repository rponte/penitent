package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A text: a {@code VARCHAR2}, a {@code CHAR}, their national kinds, a {@code LONG}. */
public final class OracleText extends Family implements OracleType {

	OracleText(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return TEXT_TAKES;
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
}
