package com.example.shop.composites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 2, composites: {@link Customers} calls {@code CUSTOMERS_PKG} with OBJECT types, one inside another, a RECORD
 * with an OBJECT and a collection, a RECORD with a {@code NOT NULL} field, and a {@code customers%ROWTYPE}, as records
 * and a JavaBean. Each test creates the customers it needs, and its transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Composites: OBJECT types, a RECORD and a %ROWTYPE, as records and JavaBeans")
class CustomersTest {

	@Autowired Customers customers;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	@Test
	@DisplayName("an OBJECT with an OBJECT inside it is sent as a record with a record inside it")
	void sends_an_object_with_an_object_inside() {
		// arrange
		CustomerCard card = new CustomerCard(null, "Ana Lima",
				new Address("Rua das Flores, 10", "Fortaleza", "60000-000"));

		// act
		long id = customers.addCustomer(card);

		// assert
		assertThat(jdbc.queryForMap("SELECT name, street, city, zip FROM customers WHERE id = ?", id))
				.containsExactlyInAnyOrderEntriesOf(Map.of("NAME", "Ana Lima", "STREET", "Rua das Flores, 10",
						"CITY", "Fortaleza", "ZIP", "60000-000"));
	}

	@Test
	@DisplayName("an OBJECT with an OBJECT inside it is read into a record with a record inside it")
	void reads_an_object_with_an_object_inside() {
		// arrange
		long id = customerWith("Bruno Costa", "Av. Beira Mar, 200", "Recife", "50000-000");

		// act
		CustomerCard card = customers.cardOf(id);

		// assert
		assertThat(card).isEqualTo(new CustomerCard(id, "Bruno Costa",
				new Address("Av. Beira Mar, 200", "Recife", "50000-000")));
	}

	@Test
	@DisplayName("an OBJECT goes and comes back as a record, its attributes matched by name, ZIP by @PlsqlAttr")
	void sends_and_reads_an_object() {
		// arrange
		Address typed = new Address("  rua das flores, 10 ", "fortaleza", "60000-000");

		// act
		Address normalized = customers.normalize(typed);

		// assert
		assertThat(normalized).isEqualTo(new Address("Rua Das Flores, 10", "FORTALEZA", "60000000"));
	}

	@Test
	@DisplayName("a text longer than an OBJECT's attribute declares is refused before the call, naming the attribute")
	void refuses_a_text_longer_than_its_attribute() {
		// arrange: STREET is a VARCHAR2(100)
		Address tooLong = new Address("Rua " + "a".repeat(97), "Fortaleza", "60000-000");

		// act, assert
		assertThatThrownBy(() -> customers.normalize(tooLong))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("normalize(Address): STREET of SHOP.ADDRESS_T is a VARCHAR2(100 BYTE), and the value has 101"
						+ " bytes in the database's character set, more than it holds: shorten it in Java, as the routine"
						+ " expects, or declare it longer");
	}

	@Test
	@DisplayName("a null into a RECORD's NOT NULL field is refused before the call, naming the field and the switch")
	void refuses_a_null_into_a_not_null_field() {
		// arrange
		long id = customerWith("Jaqueline Rocha", "Rua E, 5", "Recife", "50000-000");

		// act
		customers.updateContact(new CustomerContact(id, "jaque@example.com"));

		// assert
		assertThat(jdbc.queryForObject("SELECT email FROM customers WHERE id = ?", String.class, id))
				.isEqualTo("jaque@example.com");
		assertThatThrownBy(() -> customers.updateContact(new CustomerContact(null, "nobody@example.com")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("updateContact(CustomerContact): CUSTOMER_ID of SHOP.CUSTOMERS_PKG.CONTACT_REC is"
						+ " NOT NULL in PL/SQL, and CustomerContact.customerId is null: Penitent would send NULL there.")
				.hasMessageEndingWith("Give it a value, the initial value the type declares if the routine expects no"
						+ " other; or turn PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off, to send the NULL at that risk");
	}

	@Test
	@DisplayName("a RECORD is read into a record, with the OBJECT and the collection it holds")
	void reads_a_record_with_an_object_and_a_collection() {
		// arrange
		long id = customerWith("Carla Dias", "Rua do Sol, 5", "Natal", "59000-000");
		jdbc.update("INSERT INTO customer_tags (customer_id, tag) VALUES (?, 'wholesale')", id);
		jdbc.update("INSERT INTO customer_tags (customer_id, tag) VALUES (?, 'newsletter')", id);

		// act
		CustomerSummary summary = customers.summaryOf(id);

		// assert
		assertThat(summary.customerId()).isEqualTo(id);
		assertThat(summary.name()).isEqualTo("Carla Dias");
		assertThat(summary.address()).isEqualTo(new Address("Rua do Sol, 5", "Natal", "59000-000"));
		assertThat(summary.tags()).containsExactly("newsletter", "wholesale");
	}

	@Test
	@DisplayName("a %ROWTYPE is read into a record, a column per component, a 'S'/'N' flag with @PlsqlBoolean")
	void reads_a_rowtype_into_a_record() {
		// arrange
		long id = customerWith("Diego Melo", "Rua Nova, 33", "Salvador", "40000-000");
		jdbc.update("UPDATE customers SET email = 'diego@example.com', vip = 'S', notes = 'Calls first' WHERE id = ?",
				id);

		// act
		Customer customer = customers.findCustomer(id);

		// assert
		assertThat(customer).isEqualTo(new Customer(id, "Diego Melo", "diego@example.com", "Rua Nova, 33", "Salvador",
				"40000-000", true, "Calls first"));
	}

	@Test
	@DisplayName("a RECORD with a field of a table's %ROWTYPE is read into a record holding the row's record")
	void reads_a_record_with_a_rowtype_field() {
		// arrange
		long id = customerWith("Elisa Rocha", "Rua das Flores, 8", "Recife", "50000-000");
		jdbc.update("UPDATE customers SET email = 'elisa@example.com', vip = 'S' WHERE id = ?", id);
		jdbc.update("INSERT INTO customer_tags (customer_id, tag) VALUES (?, 'wholesale')", id);

		// act
		CustomerProfile profile = customers.profileOf(id);

		// assert
		assertThat(profile.customer()).isEqualTo(new Customer(id, "Elisa Rocha", "elisa@example.com",
				"Rua das Flores, 8", "Recife", "50000-000", true, null));
		assertThat(profile.tagCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("a %ROWTYPE is read into a JavaBean, through its setters")
	void reads_a_rowtype_into_a_java_bean() {
		// arrange
		long id = customerWith("Elisa Rocha", "Rua Velha, 8", "Belém", "66000-000");
		jdbc.update("UPDATE customers SET vip = 'S' WHERE id = ?", id);

		// act
		CustomerBean customer = customers.findCustomerAsBean(id);

		// assert
		assertThat(customer.getId()).isEqualTo(id);
		assertThat(customer.getName()).isEqualTo("Elisa Rocha");
		assertThat(customer.getEmail()).isNull();
		assertThat(customer.getStreet()).isEqualTo("Rua Velha, 8");
		assertThat(customer.getCity()).isEqualTo("Belém");
		assertThat(customer.getPostalCode()).isEqualTo("66000-000");
		assertThat(customer.isVip()).isTrue();
		assertThat(customer.getNotes()).isNull();
	}

	@Test
	@DisplayName("a %ROWTYPE is sent from a record, and the routine writes the row from it")
	void updates_a_row_from_a_rowtype() {
		// arrange
		long id = customerWith("Fábio Nunes", "Rua A, 1", "Maceió", "57000-000");
		Customer moved = new Customer(id, "Fábio Nunes", "fabio@example.com", "Rua B, 2", "Aracaju", "49000-000",
				true, "Moved in November");

		// act
		customers.updateCustomer(moved);

		// assert
		assertThat(customers.findCustomer(id)).isEqualTo(moved);
		assertThat(jdbc.queryForObject("SELECT vip FROM customers WHERE id = ?", String.class, id)).isEqualTo("S");
	}

	@Test
	@DisplayName("a null OBJECT is sent as NULL, and a NULL returned is null")
	void sends_and_reads_a_null_object() {
		// act
		Address normalized = customers.normalize(null);

		// assert
		assertThat(normalized).isNull();
	}

	@Test
	@DisplayName("a null OBJECT inside another goes as NULL, and comes back as null")
	void sends_and_reads_a_null_object_inside_another() {
		// arrange
		CustomerCard withoutAddress = new CustomerCard(null, "Gabriel Prado", null);

		// act
		long id = customers.addCustomer(withoutAddress);
		CustomerCard card = customers.cardOf(id);

		// assert
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customers WHERE id = ? AND street IS NULL"
				+ " AND city IS NULL AND zip IS NULL", Integer.class, id)).isEqualTo(1);
		assertThat(card).isEqualTo(new CustomerCard(id, "Gabriel Prado", null));
	}

	@Test
	@DisplayName("a RECORD is never NULL in PL/SQL: one left empty comes back with null fields")
	void reads_a_record_left_empty_with_null_fields() {
		// act
		CustomerSummary summary = customers.summaryOf(-1);

		// assert
		assertThat(summary).isNotNull();
		assertThat(summary.customerId()).isNull();
		assertThat(summary.name()).isNull();
		assertThat(summary.address()).isNull();
		assertThat(summary.tags()).isNull();
	}

	@Test
	@DisplayName("a record with @PlsqlIgnoreAttributes reads a %ROWTYPE, skipping the column it ignores")
	void reads_a_rowtype_skipping_an_ignored_column() {
		// arrange
		long id = customerWith("Helena Reis", "Rua C, 3", "Teresina", "64000-000");
		jdbc.update("UPDATE customers SET notes = 'Prefers e-mail' WHERE id = ?", id);

		// act
		CustomerWithoutNotes customer = customers.findCustomerWithoutNotes(id);

		// assert
		assertThat(customer).isEqualTo(new CustomerWithoutNotes(id, "Helena Reis", null, "Rua C, 3", "Teresina",
				"64000-000", false));
	}

	@Test
	@DisplayName("a record with @PlsqlIgnoreAttributes is refused when sent, before the call: it would empty the column")
	void refuses_to_send_a_record_that_ignores_a_column() {
		// arrange
		long id = customerWith("Igor Souza", "Rua D, 4", "Natal", "59000-000");
		jdbc.update("UPDATE customers SET notes = 'Pays on delivery' WHERE id = ?", id);
		CustomersSendingWithoutNotes sending = SpringPlsqlPackages.create(CustomersSendingWithoutNotes.class,
				dataSource);
		CustomerWithoutNotes renamed = new CustomerWithoutNotes(id, "Igor S. Souza", null, "Rua D, 4", "Natal",
				"59000-000", false);

		// act, assert
		assertThatThrownBy(() -> sending.updateCustomer(renamed))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("updateCustomer(CustomerWithoutNotes): CustomerWithoutNotes ignores NOTES of"
						+ " CUSTOMERS%ROWTYPE, with @PlsqlIgnoreAttributes, so it can be read, but not sent: Penitent"
						+ " would have to send NULL there, and a routine that writes from the value, as UPDATE ... SET"
						+ " ROW, would empty it, without a word. If the routines that receive it expect NULL there,"
						+ " declare @PlsqlIgnoreAttributes(value = { \"NOTES\" }, writesNull = true)");
		assertThat(jdbc.queryForMap("SELECT name, notes FROM customers WHERE id = ?", id))
				.containsEntry("NAME", "Igor Souza")
				.containsEntry("NOTES", "Pays on delivery");
	}

	@Test
	@DisplayName("validate refuses it too, as the application's startup would")
	void validate_refuses_sending_a_record_that_ignores_a_column() {
		// arrange
		CustomersSendingWithoutNotes sending = SpringPlsqlPackages.create(CustomersSendingWithoutNotes.class,
				dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(sending))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CustomerWithoutNotes ignores NOTES of CUSTOMERS%ROWTYPE")
				.hasMessageContaining("writesNull = true");
	}

	@Test
	@DisplayName("with writesNull = true, the same record is sent with NULL in the column it ignores")
	void sends_null_in_an_ignored_column_with_writes_null() {
		// arrange
		long id = customerWith("Júlia Freitas", "Rua E, 5", "Recife", "50000-000");
		jdbc.update("UPDATE customers SET notes = 'Pays on delivery' WHERE id = ?", id);
		CustomerWithoutNotesToSend renamed = new CustomerWithoutNotesToSend(id, "Júlia F. Freitas", null, "Rua E, 5",
				"Recife", "50000-000", false);

		// act
		customers.updateCustomerWithoutNotes(renamed);

		// assert
		assertThat(jdbc.queryForMap("SELECT name, notes FROM customers WHERE id = ?", id))
				.containsEntry("NAME", "Júlia F. Freitas")
				.containsEntry("NOTES", null);
	}

	@Test
	@DisplayName("a record without a property for an attribute is refused by validate, naming the attribute")
	void refuses_a_record_missing_an_attribute() {
		// arrange
		CustomersWithAnIncompleteAddress incomplete = SpringPlsqlPackages.create(
				CustomersWithAnIncompleteAddress.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(incomplete))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage(CustomersWithAnIncompleteAddress.class.getName() + ".normalize(StreetAndCity): StreetAndCity"
						+ " does not cover attribute(s) of ADDRESS_T: [ZIP VARCHAR2]. Available properties: [STREET, CITY]."
						+ " Use @PlsqlAttr to declare the name, or @PlsqlIgnoreAttributes on the class for an attribute"
						+ " it does not map.");
	}

	/** A customer with an address, as {@code customers} has it, not a VIP, without e-mail or notes; its id. */
	private long customerWith(String name, String street, String city, String zip) {
		jdbc.update("INSERT INTO customers (name, street, city, zip) VALUES (?, ?, ?, ?)", name, street, city, zip);
		return jdbc.queryForObject("SELECT id FROM customers WHERE name = ?", Long.class, name);
	}

	/**
	 * The same package, sending the record that ignores {@code NOTES} without {@code writesNull}: refused on the call,
	 * and by the validation. Nested, so that the starter does not register it, nor validate it at startup, which would
	 * stop the application, as {@code penitent.validation.enabled} is on.
	 */
	@PlsqlPackage("CUSTOMERS_PKG")
	interface CustomersSendingWithoutNotes {

		void updateCustomer(CustomerWithoutNotes customer);
	}

	/** An address without a property for {@code ZIP}, and without {@code @PlsqlIgnoreAttributes} for it. */
	record StreetAndCity(String street, String city) {
	}

	/** The same package, declared wrong on purpose: {@code ADDRESS_T} into a record that leaves {@code ZIP} out. */
	@PlsqlPackage("CUSTOMERS_PKG")
	interface CustomersWithAnIncompleteAddress {

		StreetAndCity normalize(StreetAndCity address);
	}
}
