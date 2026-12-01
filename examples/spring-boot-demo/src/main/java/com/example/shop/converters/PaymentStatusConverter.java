package com.example.shop.converters;

import io.github.rponte.penitent.convert.PlsqlEnumCodeConverter;

/**
 * {@link PaymentStatus} by its code, for {@code @PlsqlConvert}: a code no constant has is refused, listing the known
 * ones, and {@code NULL} stays {@code null}.
 */
public class PaymentStatusConverter extends PlsqlEnumCodeConverter<PaymentStatus, String> {

	public PaymentStatusConverter() {
		super(PaymentStatus.class, String.class, PaymentStatus::code);
	}
}
