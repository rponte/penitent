package com.example.shop.composites;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * {@code CUSTOMERS_PKG}, of {@code R__customers_pkg.sql}: OBJECT types, a RECORD and a {@code %ROWTYPE}, each as a
 * record or a JavaBean whose properties Penitent matches to the attributes by name. It reads the types from the
 * dictionary, all the way down, on each method's first call, and at startup, as the validation checks every method.
 */
@PlsqlPackage("CUSTOMERS_PKG")
public interface Customers {

	/** An OBJECT with an OBJECT inside it, sent; a {@code null} address goes as a NULL {@code ADDRESS_T}. */
	long addCustomer(CustomerCard card);

	/** The same, returned; a customer without an address has a {@code null} one. */
	CustomerCard cardOf(long id);

	/**
	 * An OBJECT in and out: {@code null} goes as NULL, and the NULL returned is {@code null}. A text longer than an
	 * attribute declares, as a street past {@code VARCHAR2(100)}, is refused before the call, naming the attribute.
	 */
	Address normalize(Address address);

	/** A RECORD with an OBJECT and a collection; for an unknown id, a record whose fields are {@code null}. */
	CustomerSummary summaryOf(long id);

	/** A {@code %ROWTYPE} into a record. */
	Customer findCustomer(long id);

	/** The same {@code %ROWTYPE} into a JavaBean, from the same routine, which {@code @PlsqlRoutine} names. */
	@PlsqlRoutine("FIND_CUSTOMER")
	CustomerBean findCustomerAsBean(long id);

	/** The same {@code %ROWTYPE}, skipping the notes, which the record does not map. */
	@PlsqlRoutine("FIND_CUSTOMER")
	CustomerWithoutNotes findCustomerWithoutNotes(long id);

	/** A RECORD with a field of a table's {@code %ROWTYPE}: the customer's row read into the record it maps. */
	CustomerProfile profileOf(long id);

	/** A {@code %ROWTYPE} sent: the routine writes every column from it. */
	void updateCustomer(Customer customer);

	/** The same routine, with a record that sends NULL in the notes, as it declares: they are emptied. */
	@PlsqlRoutine("UPDATE_CUSTOMER")
	void updateCustomerWithoutNotes(CustomerWithoutNotesToSend customer);

	/**
	 * A RECORD with a field PL/SQL declares {@code NOT NULL}, {@code CUSTOMER_ID}: a {@code null} there is refused before
	 * the call, naming the field. Sent, it would reach the routine, which would update no customer, without a word.
	 */
	void updateContact(CustomerContact contact);
}
