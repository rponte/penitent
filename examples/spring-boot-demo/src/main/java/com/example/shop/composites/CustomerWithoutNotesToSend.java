package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;

/**
 * {@link CustomerWithoutNotes}, declared to be sent: {@code writesNull = true} states that the routines that receive
 * it expect {@code NULL} in {@code NOTES}. {@code UPDATE_CUSTOMER}, which writes the whole row, empties them.
 */
@PlsqlIgnoreAttributes(value = "NOTES", writesNull = true)
public record CustomerWithoutNotesToSend(Long id, String name, String email, String street, String city,
		@PlsqlAttr("ZIP") String postalCode, @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip) {
}
