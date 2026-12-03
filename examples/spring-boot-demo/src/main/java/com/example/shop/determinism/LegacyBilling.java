package com.example.shop.determinism;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.convert.PlsqlConvert;

/**
 * {@code LEGACY_BILLING_PKG}, of {@code R__legacy_billing_pkg.sql}, from Java code that keeps numbers and dates as
 * text, as older code often does. Oracle would convert such a value by the session's NLS settings, which the driver
 * takes from the JVM's locale, so the same call would answer differently by the machine. Penitent converts it in Java,
 * one way, or refuses it before the call, where only the application knows the format: what this interface declares
 * is what is converted the same everywhere, and its test shows what is refused.
 */
@PlsqlPackage("LEGACY_BILLING_PKG")
public interface LegacyBilling {

	/**
	 * Numbers as text, both ways: {@code "100.00"} sent as {@code BigDecimal} reads it, a point as the decimal
	 * separator, and the {@code NUMBER} read back as its digits, {@code "102.5"}, whatever the session's separator.
	 */
	String totalWithFee(String amount, String feePercent);

	/** A {@code PLS_INTEGER}: an integer, as {@code 3} or {@code 3.00}, is sent; a decimal is refused, not rounded. */
	BigDecimal installment(BigDecimal total, BigDecimal count);

	/** A {@code DATE} read into a {@code String}: ISO 8601, its time kept, whatever the session's date format. */
	String dueDate(LocalDate issued, int days);

	/**
	 * A date the routine takes and gives as a {@code VARCHAR2} of its own format: a {@code LocalDate} through
	 * {@link DayMonthYear}, which states it, on the parameter and on the return value. Without the converter, both are
	 * refused.
	 */
	@PlsqlConvert(DayMonthYear.class)
	LocalDate dueDateText(@PlsqlConvert(DayMonthYear.class) LocalDate issued, int days);

	/** The routine's own {@code TO_CHAR}, which still writes the number by the session's NLS settings. */
	String amountAsText(BigDecimal amount);

	/** A year as the number the routine takes; a {@code java.time.Year} would need a converter. */
	int daysInYear(int year);
}
