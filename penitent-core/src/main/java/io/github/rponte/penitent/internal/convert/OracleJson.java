package io.github.rponte.penitent.internal.convert;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.util.List;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.driver.DriverFailure;

/**
 * Oracle's {@code JSON} type, from 21c on (#594): a value is sent as its JSON text, which {@link JsonCodec#text} writes
 * from a {@code Map}, a {@code List} or a scalar, and bound with the JSON type. A driver that does not know the type
 * has a carrier of its own, chosen with the plan, which binds the text before this does.
 */
public final class OracleJson extends Family implements OracleType {

	OracleJson(OracleScalar declared) {
		super(declared);
	}

	/** Any Java type: what JSON has a form for is the codec's to say, value by value. */
	@Override
	List<Class<?>> takes() {
		return null;
	}

	/** The value's JSON text, refused where JSON has no form for it, or where a text is not JSON. */
	@Override
	Object sentValue(Object value, Where where) {
		try {
			return JsonCodec.text(value);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(where.shown() + ": " + e.getMessage(), e);
		}
	}

	/**
	 * A JSON value from its text, as the declared type takes it: see {@link JsonCodec#read}. The driver's
	 * {@code getObject} gives its own type, which needs a connection property.
	 */
	@Override
	public Object read(CallableStatement statement, int position, Class<?> declared, boolean out) throws SQLException {
		return JsonCodec.read(statement.getString(position), declared);
	}

	/**
	 * A JSON column, of the driver's code 2016, from 21c on, from its text: {@code getObject} fails with
	 * {@code ORA-18722} on driver 23, and with "getOracleObject not implemented" on driver 21, unless the connection sets
	 * {@code oracle.jdbc.jsonDefaultGetObjectType}. Told by the code, not the name, as before (#598): a column the
	 * driver gives another code is read by {@code getObject}.
	 */
	@Override
	public Object read(java.sql.ResultSet rs, int column, Class<?> declared, int code) throws SQLException {
		return code == SqlTypes.JSON ? JsonCodec.read(rs.getString(column), declared) : super.read(rs, column, declared,
				code);
	}

	/**
	 * The JSON text with the JSON type, which drivers 21 and later parse into OSON, Oracle's binary form, before
	 * sending it. The text was already checked ({@code JsonCodec.requireValid}), so what the driver still refuses here
	 * is a limit of the binary form, which each driver sets by version (#140): a key longer than 256 bytes with driver
	 * 21 ("the UTF-8 encoded key length must not be greater than 256 bytes"), or 65,535 with driver 23
	 * ({@code ORA-26338}); and nesting that driver 21 does not handle, as a bare {@code ArrayIndexOutOfBoundsException}
	 * at 10,000 levels, which driver 23 takes. Each becomes a {@code PlsqlMappingException} with the driver's own
	 * message, rather than a runtime exception escaping, or an error that looks like the database's: the library
	 * writes no such limit of its own, so a driver that raises it just works.
	 *
	 * <p>Only the driver's JSON errors are taken: its codes for JSON, {@code ORA-26300} to {@code ORA-26399} with driver
	 * 23 and the internal error {@code ORA-17001} with driver 21, and a runtime exception. Any other failure while
	 * binding goes as it is.
	 */
	@Override
	public void bind(CallableStatement statement, int position, Object bindable, boolean inOut, Where where,
			java.sql.Connection connection) throws SQLException {
		try {
			statement.setObject(position, bindable, SqlTypes.JSON);
		} catch (DriverFailure e) {
			// behind the boundary, the driver's runtime exception comes marked
			throw refused(where, (Exception) e.getCause());
		} catch (RuntimeException e) {
			throw refused(where, e);
		} catch (SQLException e) {
			int code = e.getErrorCode();
			if (code == 17001 || (code >= 26300 && code <= 26399)) {
				throw refused(where, e);
			}
			throw e;
		}
	}

	/** A routine's parameter by its name, as before; a block's as a block names it, {@code parameter DOC} (#600). */
	private static String named(Where where) {
		return where instanceof Where.Parameter parameter ? parameter.name() : where.shown();
	}

	private static PlsqlMappingException refused(Where where, Exception cause) {
		return new PlsqlMappingException(named(where) + " is Oracle's JSON type, and the driver refused the text"
				+ " while binding it, at a limit of its own: " + cause.getClass().getSimpleName() + ": "
				+ cause.getMessage(), cause);
	}
}
