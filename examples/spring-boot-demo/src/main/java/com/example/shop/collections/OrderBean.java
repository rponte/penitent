package com.example.shop.collections;

/**
 * A row of the cursor {@code SEARCH_ORDERS} opens, as a JavaBean: a constructor without arguments, and a getter and a
 * setter for each column, {@code ID}, {@code CUSTOMER_ID} and {@code STATUS}.
 */
public class OrderBean {

	private Long id;
	private Long customerId;
	private OrderStatus status;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Long getCustomerId() {
		return customerId;
	}

	public void setCustomerId(Long customerId) {
		this.customerId = customerId;
	}

	public OrderStatus getStatus() {
		return status;
	}

	public void setStatus(OrderStatus status) {
		this.status = status;
	}
}
