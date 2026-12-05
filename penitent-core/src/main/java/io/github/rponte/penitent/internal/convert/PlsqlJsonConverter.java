package io.github.rponte.penitent.internal.convert;

import java.sql.Clob;
import java.sql.SQLException;

import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A {@link PlsqlJson} as its text, into and out of a {@code VARCHAR2} or a {@code CLOB}, as JSON lives on 19c (#136):
 * the Java type says that the text is JSON, and the text read back is checked as one sent is. Oracle's {@code JSON}
 * type goes through {@link JsonCodec} instead, which gives one already made.
 */
final class PlsqlJsonConverter implements BuiltInConverter<PlsqlJson> {

	@Override
	public Object toDatabase(PlsqlJson value) {
		return value.text();
	}

	@Override
	public PlsqlJson fromDatabase(Object raw) {
		if (raw instanceof PlsqlJson json) {
			return json;
		}
		if (raw instanceof String text) {
			return JsonCodec.documentOf(text);
		}
		if (raw instanceof Clob clob) {
			try {
				return JsonCodec.documentOf(clob.getSubString(1, Math.toIntExact(clob.length())));
			} catch (SQLException e) {
				throw new ScalarCodec.ConversionException("failed to read a CLOB: " + e.getMessage(), e);
			}
		}
		throw new ScalarCodec.ConversionException("cannot convert " + raw.getClass().getName() + " to PlsqlJson, whose"
				+ " document comes from a JSON, a VARCHAR2 or a CLOB");
	}
}
