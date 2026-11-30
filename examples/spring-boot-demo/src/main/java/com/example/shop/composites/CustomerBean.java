package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;

/**
 * The same {@code CUSTOMERS%ROWTYPE} as {@link Customer}, as a JavaBean: a constructor without arguments, and a getter
 * and a setter for each column. Penitent's annotations go on the field, in one place only, and the values go through
 * the getters and the setters.
 */
public class CustomerBean {

	private Long id;
	private String name;
	private String email;
	private String street;
	private String city;
	@PlsqlAttr("ZIP")
	private String postalCode;
	@PlsqlBoolean(trueValue = "S", falseValue = "N")
	private boolean vip;
	private String notes;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getStreet() {
		return street;
	}

	public void setStreet(String street) {
		this.street = street;
	}

	public String getCity() {
		return city;
	}

	public void setCity(String city) {
		this.city = city;
	}

	public String getPostalCode() {
		return postalCode;
	}

	public void setPostalCode(String postalCode) {
		this.postalCode = postalCode;
	}

	public boolean isVip() {
		return vip;
	}

	public void setVip(boolean vip) {
		this.vip = vip;
	}

	public String getNotes() {
		return notes;
	}

	public void setNotes(String notes) {
		this.notes = notes;
	}
}
