package io.github.rponte.penitent.internal.convert;

import java.util.List;

/** A {@code BINARY_FLOAT} or a {@code BINARY_DOUBLE}: a number, which holds a {@code NaN} and the infinities. */
public final class OracleBinaryFloat extends Family implements OracleType {

	OracleBinaryFloat(OracleScalar declared) {
		super(declared);
	}

	@Override
	List<Class<?>> takes() {
		return NUMBER_TAKES;
	}

	/**
	 * A number's text as a number, read the same way on every session (#199), and a number the type does not hold
	 * refused, rather than approximated (#508).
	 */
	@Override
	Object sentValue(Object value, Where where) {
		Object number = value instanceof CharSequence text ? TextConversions.numberOf(text.toString(), declared(), where)
				: value;
		return number == null ? null : BinaryFloatingPoint.sent(number, declared(), where);
	}

	/** As the driver takes it, a {@code Double} or a {@code Float}, a flag's literal included (#508, #555). */
	@Override
	Object encodedValue(Object value) {
		return BinaryFloatingPoint.encoded(value, declared().type());
	}

	/** A number bound with its type: as the default NUMBER, a NaN or an infinity fails in the driver. */
	@Override
	public void bind(java.sql.CallableStatement statement, int position, Object bindable, boolean inOut,
			Where.Parameter where, java.sql.Connection connection) throws java.sql.SQLException {
		String type = declared().type();
		if (bindable instanceof Number number && ("BINARY_DOUBLE".equals(type) || "BINARY_FLOAT".equals(type))) {
			SqlTypes.setBinaryFloatingPoint(statement, position, number, type);
		} else {
			super.bind(statement, position, bindable, inOut, where, connection);
		}
	}

	/** {@code NaN} and the infinities, which a {@code BINARY_*} holds. */
	@Override
	void requireFiniteBound(Object value, Where.Parameter where) {
	}

	/** A magnitude beyond {@code NUMBER}'s, which a {@code BINARY_*} holds. */
	@Override
	void requireWithinNumberBound(Object value, Where.Parameter where) {
	}
}
