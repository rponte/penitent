package com.example.shop.determinism;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import io.github.rponte.penitent.convert.PlsqlConverter;

/**
 * A {@link LocalDate} as the text {@code LEGACY_BILLING_PKG} takes and gives, {@code DD/MM/YYYY}: the format only the
 * application knows, stated at a single point, for {@code @PlsqlConvert}. Penitent would not guess it, either way.
 */
public class DayMonthYear implements PlsqlConverter<LocalDate, String> {

	private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu");

	@Override
	public String toDatabase(LocalDate date) {
		return date == null ? null : date.format(FORMAT);
	}

	@Override
	public LocalDate fromDatabase(String text) {
		return text == null ? null : LocalDate.parse(text, FORMAT);
	}
}
