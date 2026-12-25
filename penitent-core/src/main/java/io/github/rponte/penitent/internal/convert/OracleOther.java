package io.github.rponte.penitent.internal.convert;

import java.util.List;

/**
 * A type no rule of the families checks: {@code XMLTYPE} and the types Penitent does not know, which keep their own
 * code, as decision 0002 leaves them (#567). {@code JSON} has a family of its own, {@link OracleJson} (#594).
 */
public final class OracleOther extends Family implements OracleType {

	OracleOther(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return null;
	}
}
