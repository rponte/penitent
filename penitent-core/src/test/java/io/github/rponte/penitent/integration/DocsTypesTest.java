package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.DocsTypesTest.Customers.Address;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * The examples of docs/types.md. The regions are what the page shows, and {@link DocsPagesTest}
 * checks that the page still shows them. The page shows the records next to the methods that use
 * them, and both are valid inside an interface, so the regions live in {@link Customers}.
 */
class DocsTypesTest extends OracleIntegrationTest {

	@PlsqlPackage("CUSTOMERS_PKG")
	interface Customers {

		// snippet: types/date-methods
		Optional<LocalDate> bornOn(long id);
		LocalDateTime createdAt(long id);
		// end-snippet

		// snippet: types/boolean-methods
		boolean isVip(long id);

		@PlsqlBoolean(trueValue = "S", falseValue = "N")
		boolean vipFlag(long id);
		// end-snippet

		// snippet: types/time-zone-method
		OffsetDateTime deliveryDeadline(OffsetDateTime orderedAt);
		// end-snippet

		// snippet: types/object
		public record Address(String street, String city, String zipCode) {
		}

		Address normalizeAddress(Address address);
		// end-snippet

		// snippet: types/transient
		record Labeled(String street, String city, String zipCode, @PlsqlTransient String label) { }
		// end-snippet

		@PlsqlRoutine("NORMALIZE_ADDRESS")
		Labeled normalizeLabeled(Labeled address);

		// snippet: types/ignore-attributes
		@PlsqlIgnoreAttributes("ZIP_CODE")
		public record CityAddress(String street, String city) {
		}
		// end-snippet

		// snippet: types/ignore-attributes-writes-null
		@PlsqlIgnoreAttributes(value = "ZIP_CODE", writesNull = true)
		public record CityAddressToSend(String street, String city) {
		}
		// end-snippet

		/** The summary, its address read as a CityAddress. */
		record CitySummary(Long customerId, String name, CityAddress address, List<String> tags) {
		}

		@PlsqlRoutine("SUMMARY")
		CitySummary citySummary(long id);

		@PlsqlRoutine("NORMALIZE_ADDRESS")
		CityAddress normalizeCity(CityAddress address);

		@PlsqlRoutine("NORMALIZE_ADDRESS")
		CityAddress normalizeCityToSend(CityAddressToSend address);

		// snippet: types/rowtype
		public record Customer(Long id, String name, String taxId, String tier,
		                       @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip,
		                       LocalDate bornOn, LocalDateTime createdAt) {
		}

		Customer findCustomer(long id);
		// end-snippet

		// snippet: types/record
		public record CustomerSummary(Long customerId, String name, Address address, List<String> tags) {
		}

		CustomerSummary summary(long id);
		// end-snippet

		// snippet: types/collection-methods
		List<String> tagsOf(long id);

		int countTags(List<String> tags);
		int countTags(Set<String> tags);
		int countTags(String[] tags);

		List<String> cities(List<Address> addresses);
		// end-snippet

		// snippet: types/cursor
		public enum OrderStatus { OPEN, CANCELLED }

		public record OrderRow(Long id, BigDecimal total, OrderStatus status) {
		}

		List<OrderRow> ordersOf(long customerId);
		// end-snippet
	}

	static class Broken {

		record Address(String street, String city) {
		}

		@PlsqlPackage("CUSTOMERS_PKG")
		interface Customers {
			boolean vipFlag(long id);

			LocalDateTime deliveryDeadline(LocalDateTime orderedAt);

			Address normalizeAddress(Address address);
		}
	}

	@PlsqlPackage("ORDERS_PKG")
	interface Orders {
		void placeOrder(long customerId, BigDecimal total, PlsqlOut<Long> orderId);

		void cancelOrder(long orderId);
	}

	private final Customers customers = PlsqlPackages.create(Customers.class, DATA_SOURCE);

	@Test
	@DisplayName("booleans: native BOOLEAN, and other literals with @PlsqlBoolean")
	void booleans() {
		assertThat(customers.isVip(1)).isTrue();
		assertThat(customers.vipFlag(1)).isTrue();
		assertThat(customers.vipFlag(2)).isFalse();
	}

	@Test
	@DisplayName("dates, and Optional for NULL")
	void dates() {
		// snippet: types/date-calls
		customers.bornOn(1);      // Optional[1990-04-12]
		customers.bornOn(2);      // Optional.empty
		customers.createdAt(1);   // 2025-01-15T09:30
		// end-snippet

		assertThat(customers.bornOn(1)).hasToString("Optional[1990-04-12]");
		assertThat(customers.bornOn(2)).hasToString("Optional.empty");
		assertThat(customers.createdAt(1)).hasToString("2025-01-15T09:30");
	}

	@Test
	@DisplayName("a TIMESTAMP WITH TIME ZONE keeps its offset")
	void time_zones() {
		// snippet: types/time-zone-call
		customers.deliveryDeadline(OffsetDateTime.parse("2025-03-10T18:00-03:00"));   // 2025-03-12T18:00-03:00
		// end-snippet

		assertThat(customers.deliveryDeadline(OffsetDateTime.parse("2025-03-10T18:00-03:00")))
				.hasToString("2025-03-12T18:00-03:00");
	}

	@Test
	@DisplayName("@PlsqlIgnoreAttributes: read without ZIP_CODE; sending refused, unless writesNull")
	void ignore_attributes() {
		assertThat(customers.citySummary(1).address()).isEqualTo(new Customers.CityAddress("Rua das Flores 10", "Fortaleza"));
		assertThatThrownBy(() -> customers.normalizeCity(new Customers.CityAddress("rua das flores 10", "Fortaleza")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "types.md#ignored-attribute-sent"));
		assertThat(customers.normalizeCityToSend(new Customers.CityAddressToSend("rua das flores 10", "Fortaleza")))
				.isEqualTo(new Customers.CityAddress("Rua Das Flores 10", "FORTALEZA"));
	}

	@Test
	@DisplayName("a @PlsqlTransient component: not sent, and read as null")
	void transient_component() {
		assertThat(customers.normalizeLabeled(
				new Customers.Labeled("rua das flores 10", "Fortaleza", "60000-000", "Home")))
				.isEqualTo(new Customers.Labeled("Rua Das Flores 10", "FORTALEZA", "60000000", null));
	}

	@Test
	@DisplayName("OBJECT, %ROWTYPE and a RECORD with nested types")
	void composites() {
		// snippet: types/object-call
		customers.normalizeAddress(new Address("rua das flores 10", "Fortaleza", "60000-000"));
		// Address[street=Rua Das Flores 10, city=FORTALEZA, zipCode=60000000]
		// end-snippet

		assertThat(customers.normalizeAddress(new Customers.Address("rua das flores 10", "Fortaleza", "60000-000")))
				.hasToString("Address[street=Rua Das Flores 10, city=FORTALEZA, zipCode=60000000]");

		// snippet: types/rowtype-call
		customers.findCustomer(1);
		// Customer[id=1, name=Ana Lima, taxId=12345678901, tier=G, vip=true, bornOn=1990-04-12, createdAt=2025-01-15T09:30]
		// end-snippet

		assertThat(customers.findCustomer(1)).hasToString("Customer[id=1, name=Ana Lima, taxId=12345678901, tier=G, "
				+ "vip=true, bornOn=1990-04-12, createdAt=2025-01-15T09:30]");

		assertThat(customers.summary(1)).isEqualTo(new Customers.CustomerSummary(1L, "Ana Lima",
				new Customers.Address("Rua das Flores 10", "Fortaleza", "60000000"), List.of("vip", "newsletter")));
	}

	@Test
	@DisplayName("collections, as a parameter and as a return value")
	void collections() {
		// snippet: types/collection-calls
		customers.tagsOf(1);                                    // [vip, newsletter]
		customers.countTags(new String[] { "a", "b", "c" });   // 3
		customers.cities(List.of(
		        new Address("Rua A 1", "Fortaleza", "60000000"),
		        new Address("Rua B 2", "Recife", "50000000"))); // [Fortaleza, Recife]
		// end-snippet

		assertThat(customers.tagsOf(1)).containsExactly("vip", "newsletter");
		assertThat(customers.tagsOf(2)).isEmpty();
		assertThat(customers.countTags(List.of("vip", "newsletter"))).isEqualTo(2);
		assertThat(customers.countTags(Set.of("vip"))).isEqualTo(1);
		assertThat(customers.countTags(new String[] { "a", "b", "c" })).isEqualTo(3);
		assertThat(customers.cities(List.of(
				new Customers.Address("Rua A 1", "Fortaleza", "60000000"),
				new Customers.Address("Rua B 2", "Recife", "50000000"))))
				.containsExactly("Fortaleza", "Recife");
	}

	@Test
	@DisplayName("cursors, of rows and of a single column")
	void cursors() {
		Orders orders = PlsqlPackages.create(Orders.class, DATA_SOURCE);
		PlsqlOut<Long> first = new PlsqlOut<>();
		PlsqlOut<Long> second = new PlsqlOut<>();
		orders.placeOrder(201, new BigDecimal("100.00"), first);
		orders.placeOrder(201, new BigDecimal("40.00"), second);
		orders.cancelOrder(second.get());

		// snippet: types/cursor-call
		customers.ordersOf(201);
		// [OrderRow[id=1, total=100, status=OPEN], OrderRow[id=2, total=40, status=CANCELLED]]
		// end-snippet

		assertThat(customers.ordersOf(201)).containsExactly(
				new Customers.OrderRow(first.get(), new BigDecimal("100"), Customers.OrderStatus.OPEN),
				new Customers.OrderRow(second.get(), new BigDecimal("40"), Customers.OrderStatus.CANCELLED));
	}

	@Test
	@DisplayName("the messages shown on the page")
	void mismatches() {
		Broken.Customers broken = PlsqlPackages.create(Broken.Customers.class, DATA_SOURCE);

		assertThatThrownBy(() -> broken.vipFlag(1))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), Broken.class),
						"types.md#boolean-literal", "troubleshooting.md#boolean-literal"));

		assertThatThrownBy(() -> broken.deliveryDeadline(LocalDateTime.now()))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), Broken.class),
						"types.md#local-on-tstz", "troubleshooting.md#local-on-tstz"));

		assertThatThrownBy(() -> broken.normalizeAddress(new Broken.Address("Rua A 1", "Fortaleza")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), Broken.class),
						"types.md#missing-attribute", "troubleshooting.md#missing-attribute"));
	}

	@PlsqlPackage("CUSTOMER_FLAGS_PKG")
	interface Statuses {

		// snippet: types/twin-readers
		public class CustomerStatus {
		    private Boolean active;

		    @PlsqlTransient // a convenience of the application's: getActive() maps ACTIVE, null included
		    public boolean isActive() { return Boolean.TRUE.equals(active); }

		    public Boolean getActive() { return active; }

		    public void setActive(Boolean active) { this.active = active; }
		}
		// end-snippet

		CustomerStatus statusOf(long id);

		String activeOf(CustomerStatus status);
	}

	@Test
	@DisplayName("isActive() and getActive(), the first marked @PlsqlTransient: getActive() maps, null included")
	void twin_readers() {
		Statuses statuses = pkg(Statuses.class);
		assertThat(statuses.statusOf(1).getActive()).isTrue();
		assertThat(statuses.statusOf(2).getActive()).isFalse();
		assertThat(statuses.statusOf(3).getActive()).isNull();
		assertThat(statuses.statusOf(3).isActive()).isFalse();
		assertThat(statuses.activeOf(statuses.statusOf(3))).isEqualTo("NULL");
		assertThat(statuses.activeOf(statuses.statusOf(1))).isEqualTo("Y");
	}

	@PlsqlPackage("CUSTOMER_TAGS_PKG")
	interface CustomerTagsPkg {

		// snippet: types/null-collection-methods
		List<String> tagsOf(long id);

		@PlsqlRoutine("TAGS_OF")
		Optional<List<String>> tagsIfAny(long id);

		default List<String> tagsOrNone(long id) {
		    return tagsIfAny(id).orElse(List.of());
		}

		String tagsGiven(List<String> tags);
		// end-snippet

		// snippet: types/null-collection-record
		public record CustomerTags(Long customerId, List<String> tags) {
		    public CustomerTags {
		        tags = tags == null ? List.of() : tags;   // a NULL collection read as an empty list
		    }
		}

		CustomerTags cardOf(long id);
		// end-snippet

		void tagsOut(long id, PlsqlOut<List<String>> tags);
	}

	@Test
	@DisplayName("a NULL collection is null, an empty one an empty list, and Optional for neither null")
	void null_collections() {
		CustomerTagsPkg tags = pkg(CustomerTagsPkg.class);

		// snippet: types/null-collection-calls
		tags.tagsOf(1);              // [vip]
		tags.tagsOf(2);              // []
		tags.tagsOf(3);              // null: the collection is NULL
		tags.tagsIfAny(3);           // Optional.empty
		tags.tagsIfAny(2);           // Optional[[]]
		tags.tagsOrNone(3);          // []
		tags.tagsGiven(null);        // NULL
		tags.tagsGiven(List.of());   // COUNT=0
		// end-snippet

		assertThat(tags.tagsOf(1)).containsExactly("vip");
		assertThat(tags.tagsOf(2)).isEmpty();
		assertThat(tags.tagsOf(3)).isNull();
		assertThat(tags.tagsIfAny(3)).hasToString("Optional.empty");
		assertThat(tags.tagsIfAny(2)).hasToString("Optional[[]]");
		assertThat(tags.tagsOrNone(3)).isEmpty();
		assertThat(tags.tagsGiven(null)).isEqualTo("NULL");
		assertThat(tags.tagsGiven(List.of())).isEqualTo("COUNT=0");

		// snippet: types/null-collection-record-calls
		tags.cardOf(3).tags();                     // []: the record's constructor made it empty
		tags.tagsGiven(tags.cardOf(3).tags());     // COUNT=0: sent back as an empty collection, not NULL
		// end-snippet

		assertThat(tags.cardOf(3).tags()).isEmpty();
		assertThat(tags.tagsGiven(tags.cardOf(3).tags())).isEqualTo("COUNT=0");
	}

	@Test
	@DisplayName("an OUT that is NULL, read with PlsqlOut's helpers")
	void out_null() {
		CustomerTagsPkg tags = pkg(CustomerTagsPkg.class);

		// snippet: routines/out-null-call
		PlsqlOut<List<String>> found = new PlsqlOut<>();
		tags.tagsOut(3, found);

		found.get();                                   // null: the collection is NULL
		found.isPresent();                             // false
		found.orElse(List.of());                       // []
		found.toOptional().map(List::size).orElse(0);  // 0
		// end-snippet

		assertThat(found.get()).isNull();
		assertThat(found.isPresent()).isFalse();
		assertThat(found.orElse(List.of())).isEmpty();
		assertThat(found.toOptional().map(List::size).orElse(0)).isZero();
		tags.tagsOut(2, found);
		assertThat(found.isPresent()).isTrue();
	}

	@PlsqlPackage("CUSTOMER_ACTIVE_PKG")
	interface CustomerActive {

		// snippet: types/boolean-null-as
		@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		boolean activeFlag(long id);
		// end-snippet
	}

	@Test
	@DisplayName("a flag whose NULL reads as false, with nullAs")
	void boolean_null_as() {
		CustomerActive flags = pkg(CustomerActive.class);

		// snippet: types/boolean-null-as-calls
		flags.activeFlag(1);   // true
		flags.activeFlag(2);   // false
		flags.activeFlag(3);   // false: the flag is NULL
		// end-snippet

		assertThat(flags.activeFlag(1)).isTrue();
		assertThat(flags.activeFlag(2)).isFalse();
		assertThat(flags.activeFlag(3)).isFalse();
	}

	@PlsqlPackage("SURVEY_PKG")
	interface Survey {

		// snippet: types/boolean-collection
		String tally(List<Boolean> answers);         // driver 23
		// end-snippet

		// snippet: types/boolean-collection-wrapper
		String tallyNumbers(List<Boolean> answers);  // any driver: TALLY_NUMBERS takes SYS.ODCINUMBERLIST
		// end-snippet
	}

	interface CustomerOrders {

		// snippet: types/nested-cursor
		public record OrderLine(Long id, BigDecimal total, String status) {
		}

		public record CustomerWithOrders(Long id, String name, List<OrderLine> orders) {
		}

		@PlsqlBlock("""
				BEGIN
				  OPEN :result FOR
				    SELECT c.id, c.name,
				           CURSOR(SELECT o.id, o.total, o.status
				                    FROM orders o
				                   WHERE o.customer_id = c.id
				                   ORDER BY o.id) AS orders
				      FROM customers c
				     WHERE c.id BETWEEN :fromId AND :toId
				     ORDER BY c.id;
				END;""")
		List<CustomerWithOrders> withOrders(long fromId, long toId);
		// end-snippet

		@PlsqlBlock("BEGIN INSERT INTO customers (id, name) VALUES (:id, :name); END;")
		void register(long id, String name);
	}

	@Test
	@DisplayName("a column that is a cursor, read into a List")
	void nested_cursor() {
		CustomerOrders customerOrders = PlsqlPackages.create(CustomerOrders.class, DATA_SOURCE);
		Orders orders = PlsqlPackages.create(Orders.class, DATA_SOURCE);
		customerOrders.register(411, "Carla Dias");
		customerOrders.register(412, "Davi Melo");
		PlsqlOut<Long> first = new PlsqlOut<>();
		PlsqlOut<Long> second = new PlsqlOut<>();
		orders.placeOrder(411, new BigDecimal("100.00"), first);
		orders.placeOrder(411, new BigDecimal("40.00"), second);
		CustomerOrders customers = customerOrders;

		// snippet: types/nested-cursor-call
		customers.withOrders(411, 412);
		// [CustomerWithOrders[id=411, name=Carla Dias, orders=[OrderLine[id=1, total=100, status=OPEN],
		//                                                      OrderLine[id=2, total=40, status=OPEN]]],
		//  CustomerWithOrders[id=412, name=Davi Melo, orders=[]]]
		// end-snippet

		assertThat(customers.withOrders(411, 412)).containsExactly(
				new CustomerOrders.CustomerWithOrders(411L, "Carla Dias", List.of(
						new CustomerOrders.OrderLine(first.get(), new BigDecimal("100"), "OPEN"),
						new CustomerOrders.OrderLine(second.get(), new BigDecimal("40"), "OPEN"))),
				new CustomerOrders.CustomerWithOrders(412L, "Davi Melo", List.of()));
	}

	@PlsqlPackage("CUSTOMER_API")
	interface CustomerApi {

		List<CustomerOrders.CustomerWithOrders> withOrders(long pFromId, long pToId);
	}

	@Test
	@DisplayName("a column that is a cursor, read into a List from a package function's cursor")
	void nested_cursor_from_a_package_function() {
		CustomerOrders customerOrders = PlsqlPackages.create(CustomerOrders.class, DATA_SOURCE);
		Orders orders = PlsqlPackages.create(Orders.class, DATA_SOURCE);
		customerOrders.register(413, "Carla Dias");
		customerOrders.register(414, "Davi Melo");
		PlsqlOut<Long> first = new PlsqlOut<>();
		PlsqlOut<Long> second = new PlsqlOut<>();
		orders.placeOrder(413, new BigDecimal("100.00"), first);
		orders.placeOrder(413, new BigDecimal("40.00"), second);
		CustomerApi customerApi = PlsqlPackages.create(CustomerApi.class, DATA_SOURCE);

		assertThat(customerApi.withOrders(413, 414)).containsExactly(
				new CustomerOrders.CustomerWithOrders(413L, "Carla Dias", List.of(
						new CustomerOrders.OrderLine(first.get(), new BigDecimal("100"), "OPEN"),
						new CustomerOrders.OrderLine(second.get(), new BigDecimal("40"), "OPEN"))),
				new CustomerOrders.CustomerWithOrders(414L, "Davi Melo", List.of()));
	}

	interface SurveyBlocks {

		// snippet: types/boolean-collection-block
		@PlsqlBlock("""
				DECLARE
				  l_answers survey_pkg.answer_list_t := survey_pkg.answer_list_t();
				  l_numbers SYS.ODCINUMBERLIST := :answers;
				BEGIN
				  FOR i IN 1 .. l_numbers.COUNT LOOP
				    l_answers.EXTEND;
				    l_answers(i) := CASE l_numbers(i) WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;
				  END LOOP;
				  :result := survey_pkg.tally(l_answers);
				END;""")
		String tally(@PlsqlType("SYS.ODCINUMBERLIST") List<Boolean> answers);
		// end-snippet
	}

	@Test
	@DisplayName("a collection of BOOLEAN: sent with driver 23, refused before; the wrapper and the block with any driver")
	void boolean_collection() {
		Survey survey = pkg(Survey.class);
		SurveyBlocks blocks = PlsqlPackages.create(SurveyBlocks.class, DATA_SOURCE);
		List<Boolean> answers = java.util.Arrays.asList(true, false, null, true);

		// snippet: types/boolean-collection-calls
		survey.tallyNumbers(answers);   // "yes=2 no=1 blank=1"
		blocks.tally(answers);          // "yes=2 no=1 blank=1"
		// end-snippet

		assertThat(survey.tallyNumbers(answers)).isEqualTo("yes=2 no=1 blank=1");
		assertThat(blocks.tally(answers)).isEqualTo("yes=2 no=1 blank=1");
		// on 11.2 a package's collection goes through lists of numbers, with every driver (#452, #733)
		if (new oracle.jdbc.OracleDriver().getMajorVersion() >= 23 || !packageTypesBound()) {
			assertThat(survey.tally(answers)).isEqualTo("yes=2 no=1 blank=1");
		} else {
			assertThatThrownBy(() -> survey.tally(answers)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is a collection of BOOLEAN");
		}
	}

	// snippet: types/plsql-json-scalar
	@PlsqlPackage("FIXTURE_JSON")
	interface Documents {
		PlsqlJson scalar();                  // FUNCTION scalar RETURN JSON, the document 42

		String kind(PlsqlJson pValue);       // two versions: kind(p_value JSON) and kind(p_value VARCHAR2)
	}
	// end-snippet

	@Test
	@DisplayName("PlsqlJson: a scalar at the top read with value(type), and the JSON version of an overload")
	void plsql_json_scalar_and_overload() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "Oracle's JSON type exists only from 21c on");
		Documents documents = pkg(Documents.class);

		// snippet: types/plsql-json-scalar-use
		int answer = documents.scalar().value(Integer.class);   // 42, converted exactly
		String version = documents.kind(PlsqlJson.of("{}"));   // "JSON": the version that takes JSON
		// end-snippet

		assertThat(answer).isEqualTo(42);
		assertThat(version).isEqualTo("JSON");
	}
}
