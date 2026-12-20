package io.github.rponte.penitent.internal.convert;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

final class OffsetDateTimeConverter implements BuiltInConverter<OffsetDateTime> {

	/**
	 * An offset of zero goes as a {@code ZonedDateTime} at {@link ZoneOffset#UTC}, which every driver stores at
	 * {@code +00:00}: driver 19 stored an {@code OffsetDateTime} of offset zero in the region {@code UTC}, and drivers 21
	 * and 23 at {@code +00:00}, the same instant shown and extracted otherwise by PL/SQL (#501). Another offset goes as
	 * it is.
	 */
	@Override
	public Object toDatabase(OffsetDateTime value) {
		return value.getOffset().equals(ZoneOffset.UTC) ? value.toZonedDateTime() : value;
	}

	@Override
	public OffsetDateTime fromDatabase(Object raw) {
		return ZonedDateTimeConverter.read(raw, OffsetDateTime.class).toOffsetDateTime();
	}
}
