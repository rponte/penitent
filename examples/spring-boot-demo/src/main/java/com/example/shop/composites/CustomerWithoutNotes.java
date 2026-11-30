package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * {@code CUSTOMERS%ROWTYPE} without its {@code NOTES}, which this record does not map: it can be read, skipping them,
 * but not sent, as Penitent would have to send {@code NULL} there, and {@code UPDATE_CUSTOMER} would store it. Sending
 * it is refused before the call; {@link CustomerWithoutNotesToSend} is the one that may be sent.
 */
@PlsqlIgnoreAttributes("NOTES")
public record CustomerWithoutNotes(Long id, String name, String email, String street, String city,
		@PlsqlAttr("ZIP") String postalCode, @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip) {
}
