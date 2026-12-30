package io.github.rponte.penitent.internal.binding;

import java.util.Map;

/**
 * A RECORD or a {@code %ROWTYPE} held in Java, not by the driver: its type's name and its attributes, in the order of
 * the type, a nested RECORD a {@code LocalStruct} too. Where the driver binds no type a package declares, Oracle 11.2
 * (#452), the library builds one in place of {@code createStruct}, and the call's block sends it field by field
 * ({@code RecordFields}); and reads one back the same way, which the binding reads as a driver's {@code Struct}.
 */
public final class LocalStruct implements java.sql.Struct {

	private final String typeName;
	private final Object[] attributes;

	public LocalStruct(String typeName, Object[] attributes) {
		this.typeName = typeName;
		this.attributes = attributes.clone();
	}

	@Override
	public String getSQLTypeName() {
		return typeName;
	}

	@Override
	public Object[] getAttributes() {
		return attributes.clone();
	}

	@Override
	public Object[] getAttributes(Map<String, Class<?>> map) {
		return getAttributes();
	}

	@Override
	public String toString() {
		return typeName + java.util.Arrays.deepToString(attributes);
	}
}
