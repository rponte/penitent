package com.example.shop.converters;

/** Stored by a one-letter code, which is not the constant's name: it needs a converter, by code. */
public enum PaymentStatus {
	PENDING("P"), APPROVED("A"), REFUSED("R");

	private final String code;

	PaymentStatus(String code) {
		this.code = code;
	}

	public String code() {
		return code;
	}
}
