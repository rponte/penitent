package io.github.rponte.penitent.internal.convert;

import java.sql.Date;
import java.time.LocalDate;

/**
 * {@code java.sql.Date}, by its date (#204): sent as its {@code toLocalDate()}, which {@link LocalDateConverter}'s
 * way builds as a {@code DATE} at midnight without the JVM's time zone, and read as the {@code LocalDate} a
 * {@code DATE} or a {@code TIMESTAMP} gives. It went to the driver as it was, an instant in the JVM's zone: on the day
 * São Paulo had no midnight, {@code 2018-11-04} became {@code 01:00}; and was read in a return value and an
 * {@code OUT} only.
 */
final class SqlDateConverter implements BuiltInConverter<Date> {

	private final LocalDateConverter dates = new LocalDateConverter();

	@Override
	public Object toDatabase(Date value) {
		return value.toLocalDate();
	}

	@Override
	public Date fromDatabase(Object raw) {
		LocalDate date = dates.fromDatabase(raw);
		return Date.valueOf(date);
	}
}
