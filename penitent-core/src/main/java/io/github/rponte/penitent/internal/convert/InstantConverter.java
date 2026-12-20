package io.github.rponte.penitent.internal.convert;

import java.time.Instant;
import java.time.ZoneOffset;

final class InstantConverter implements BuiltInConverter<Instant> {

	// the driver does not accept Instant, and without an offset there is nothing to store: it goes as UTC, at the
	// offset +00:00 with every driver, as a ZonedDateTime; as an OffsetDateTime, driver 19 stored it in the region UTC
	// (#501)
	@Override
	public Object toDatabase(Instant value) {
		return value.atZone(ZoneOffset.UTC);
	}

	@Override
	public Instant fromDatabase(Object raw) {
		return ZonedDateTimeConverter.read(raw, Instant.class).toInstant();
	}
}
