package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.DocsBlocksTest.First.AddressBlocks;
import io.github.rponte.penitent.integration.DocsBlocksTest.Outputs.ProfileBlocks;
import io.github.rponte.penitent.integration.DocsBlocksTest.Text.CustomerBlocks;

/**
 * The examples of docs/anonymous-blocks.md. The regions are what the page shows, and
 * {@link DocsPagesTest} checks that the page still shows them. The page shows two versions of
 * {@code AddressBlocks}, so each one lives in its own holder.
 */
class DocsBlocksTest extends OracleIntegrationTest {

	record Address(String street, String city, String zipCode) {
	}

	enum OrderStatus {
		OPEN, CANCELLED
	}

	record OrderRow(Long id, BigDecimal total, OrderStatus status) {
	}

	static class First {

		// snippet: blocks/first
		public interface AddressBlocks {

		    @PlsqlBlock("declare l postal_address_t := :address; begin :result := l.formatted(); end;")
		    String format(@PlsqlType("POSTAL_ADDRESS_T") Address address);
		}
		// end-snippet
	}

	static class Types {

		// snippet: blocks/types
		public interface AddressBlocks {

		    // a collection parameter declares its Oracle type
		    @PlsqlBlock("declare l tag_list_t := :tags; begin :result := l.count; end;")
		    int countTags(@PlsqlType("TAG_LIST_T") List<String> tags);

		    // a collection :result declares its type in resultType
		    @PlsqlBlock(value = "begin :result := customers_pkg.tags_of(:customerId); end;", resultType = "TAG_LIST_T")
		    List<String> tagsOf(long customerId);

		    // a cursor opened with OPEN :result FOR needs nothing else
		    @PlsqlBlock("begin open :result for select id, total, status from orders where customer_id = :customerId order by id; end;")
		    List<OrderRow> ordersOf(long customerId);
		}
		// end-snippet
	}

	static class Text {

		// snippet: blocks/text
		public interface CustomerBlocks {

		    // a String: Oracle writes the DATE into it by the session
		    @PlsqlBlock("begin select born_on into :result from customers where id = :id; end;")
		    String bornOnAsText(long id);

		    // the type it is
		    @PlsqlBlock("begin select born_on into :result from customers where id = :id; end;")
		    LocalDate bornOn(long id);

		    // a text in a format of your own, stated in the block
		    @PlsqlBlock("begin select to_char(born_on, 'YYYY-MM-DD') into :result from customers where id = :id; end;")
		    String bornOnIso(long id);
		}
		// end-snippet
	}

	static class ResultOfClass {

		// snippet: blocks/result-class
		@PlsqlType("POSTAL_ADDRESS_T")
		public record PostalAddress(String street, String city, String zipCode) {
		}

		public interface AddressBlocks {

		    // no resultType: the class's @PlsqlType names the type of :result
		    @PlsqlBlock("begin :result := postal_address_t(:street, :city, :zipCode); end;")
		    PostalAddress addressOf(String street, String city, String zipCode);
		}
		// end-snippet
	}

	static class ScalarType {

		// snippet: blocks/scalar-type
		public interface NoteBlocks {

		    // the block holds the note in a VARCHAR2(10): a longer one is refused before the call
		    @PlsqlBlock("declare v_note varchar2(10) := :note; begin :result := upper(v_note); end;")
		    String shout(@PlsqlType("VARCHAR2(10)") String note);

		    // a CLOB :result, registered and read as one, past PL/SQL's 32,767 bytes
		    @PlsqlBlock(value = "declare c clob; begin for i in 1 .. :times loop c := c || :note; end loop; :result := c; end;",
		            resultType = "CLOB")
		    String repeat(String note, int times);
		}
		// end-snippet
	}

	static class Unused {

		// snippet: blocks/transient
		public interface CustomerBlocks {

		    // the block does not use locale yet: @PlsqlTransient leaves it out, and nothing checks it
		    @PlsqlBlock("begin select name into :result from customers where id = :id; end;")
		    String nameOf(long id, @PlsqlTransient Locale locale);
		}
		// end-snippet
	}

	static class Outputs {

		// snippet: blocks/outputs
		public interface ProfileBlocks {

		    // two outputs of one block: each PlsqlOut at its placeholder
		    @PlsqlBlock("begin select name, born_on into :name, :bornOn from customers where id = :id; end;")
		    void profileOf(long id, PlsqlOut<String> name, PlsqlOut<LocalDate> bornOn);

		    // an output with :result
		    @PlsqlBlock("begin :total := :amount * 1.1; :result := 'with tax'; end;")
		    String withTax(BigDecimal amount, PlsqlOut<BigDecimal> total);
		}
		// end-snippet
	}

	record OrderLine(Long id, BigDecimal total) {
	}

	static class CursorIn {

		// snippet: blocks/cursor-in
		public interface OrderTotals {

		    // the routine takes a cursor: the block opens it over a query and hands it over
		    @PlsqlBlock("declare c sys_refcursor; begin open c for select id, total from orders"
		            + " where customer_id = :customerId; :result := order_totals_pkg.total_of(c); end;")
		    BigDecimal totalOfCustomer(long customerId);

		    // or over rows sent from Java, as a TABLE OF collection
		    @PlsqlBlock("declare c sys_refcursor; begin open c for select id, total from table(:lines);"
		            + " :result := order_totals_pkg.total_of(c); end;")
		    BigDecimal totalOfLines(@PlsqlType("ORDER_LINE_LIST_T") List<OrderLine> lines);
		}
		// end-snippet
	}

	static class Broken {

		@PlsqlPackage("ORDER_TOTALS_PKG")
		interface OrderTotals {
			BigDecimal totalOf(List<OrderLine> pOrders);
		}

		interface TaxBlocks {
			@PlsqlBlock("begin :total := :total * 1.1; end;")
			void withTax(PlsqlOut<BigDecimal> total);
		}

		interface PriceBlocks {
			@PlsqlBlock("begin :price := :price * 1.1; :result := :price; end;")
			BigDecimal withTax(BigDecimal price);
		}

		interface MoveBlocks {
			@PlsqlBlock("begin :address.city := 'Recife'; end;")
			void moveTo(@PlsqlType("POSTAL_ADDRESS_T") PlsqlOut<Address> address);
		}

		interface AddressBlocks {
			@PlsqlBlock("declare l tag_list_t := :tags; begin :result := l.count; end;")
			int countTags(List<String> tags);

			@PlsqlBlock("begin :result := postal_address_t(:street, :city, :zipCode); end;")
			Address addressOf(String street, String city, String zipCode);
		}

		interface CustomerBlocks {
			@PlsqlBlock("begin select name into :result from customers where id = :id; end;")
			String nameOf(long id, Locale locale);
		}

		interface OrderBlocks {
			@PlsqlBlock("declare o json_object_t := json_object_t(:document); begin :result := o.get_string('sku'); end;")
			String skuOf(Map<String, Object> document);
		}
	}

	@PlsqlPackage("ORDERS_PKG")
	interface Orders {
		void placeOrder(long customerId, BigDecimal total, PlsqlOut<Long> orderId);
	}

	private final DataSource dataSource = DATA_SOURCE;

	@Test
	@DisplayName("a member method, through a block")
	void member_method() {
		// snippet: blocks/first-call
		AddressBlocks blocks = PlsqlPackages.create(AddressBlocks.class, dataSource);

		blocks.format(new Address("Rua das Flores 10", "Fortaleza", "60000000"));   // "Rua das Flores 10, Fortaleza 60000000"
		// end-snippet

		assertThat(blocks.format(new Address("Rua das Flores 10", "Fortaleza", "60000000")))
				.isEqualTo("Rua das Flores 10, Fortaleza 60000000");
	}

	@Test
	@DisplayName("a collection in and out, and a cursor")
	void types() {
		Types.AddressBlocks blocks = PlsqlPackages.create(Types.AddressBlocks.class, dataSource);

		assertThat(blocks.countTags(List.of("vip", "newsletter"))).isEqualTo(2);
		assertThat(blocks.tagsOf(1)).containsExactly("vip", "newsletter");

		PlsqlOut<Long> orderId = new PlsqlOut<>();
		PlsqlPackages.create(Orders.class, dataSource).placeOrder(301, new BigDecimal("75.00"), orderId);
		assertThat(blocks.ordersOf(301))
				.containsExactly(new OrderRow(orderId.get(), new BigDecimal("75"), OrderStatus.OPEN));
	}

	@Test
	@DisplayName("a String :result is written by the session; the type it is, or a format stated, is not")
	void text_result() {
		try (HikariDataSource unitedStates = sessionIn("AMERICA", "AMERICAN");
				HikariDataSource brazil = sessionIn("BRAZIL", "BRAZILIAN PORTUGUESE")) {
			assertThat(textCalls(unitedStates)).containsExactly("12-APR-90", LocalDate.of(1990, 4, 12), "1990-04-12");
			assertThat(textCalls(brazil)).containsExactly("12/04/90", LocalDate.of(1990, 4, 12), "1990-04-12");
		}
	}

	private static List<Object> textCalls(DataSource dataSource) {
		// snippet: blocks/text-call
		CustomerBlocks blocks = PlsqlPackages.create(CustomerBlocks.class, dataSource);

		blocks.bornOnAsText(1);   // "12-APR-90" on a JVM in the United States, "12/04/90" on one in Brazil
		blocks.bornOn(1);         // 1990-04-12, on every machine
		blocks.bornOnIso(1);      // "1990-04-12", on every machine
		// end-snippet

		return List.of(blocks.bornOnAsText(1), blocks.bornOn(1), blocks.bornOnIso(1));
	}

	/** A pool whose sessions are as a JVM in that territory would open them. */
	private static HikariDataSource sessionIn(String territory, String language) {
		HikariDataSource pool = newPool();
		pool.setConnectionInitSql("ALTER SESSION SET NLS_TERRITORY = '" + territory + "' NLS_LANGUAGE = '" + language
				+ "'");
		return pool;
	}

	@Test
	@DisplayName("a List without @PlsqlType fails before the call")
	void block_without_type() {
		Broken.AddressBlocks broken = PlsqlPackages.create(Broken.AddressBlocks.class, dataSource);

		assertThatThrownBy(() -> broken.countTags(List.of("vip")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-without-type"));
	}

	@Test
	@DisplayName("a composite :result takes its type from @PlsqlType on its class, and without one fails before the call")
	void composite_result_typed_by_its_class() {
		ResultOfClass.AddressBlocks blocks = PlsqlPackages.create(ResultOfClass.AddressBlocks.class, dataSource);

		assertThat(blocks.addressOf("Rua das Flores 10", "Fortaleza", "60000000"))
				.isEqualTo(new ResultOfClass.PostalAddress("Rua das Flores 10", "Fortaleza", "60000000"));

		Broken.AddressBlocks broken = PlsqlPackages.create(Broken.AddressBlocks.class, dataSource);
		assertThatThrownBy(() -> broken.addressOf("Rua das Flores 10", "Fortaleza", "60000000"))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-result-without-type"));
	}

	@Test
	@DisplayName("a block's scalar that declares its Oracle type is checked by it, and read by it")
	void scalar_type() {
		ScalarType.NoteBlocks blocks = PlsqlPackages.create(ScalarType.NoteBlocks.class, dataSource);

		assertThat(blocks.shout("hello")).isEqualTo("HELLO");
		assertThat(blocks.repeat("a".repeat(10_000), 4)).hasSize(40_000);
		assertThatThrownBy(() -> blocks.shout("much too long")).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-scalar-too-long"));
	}

	@Test
	@DisplayName("a Map in a block fails before the call, pointing at a String with the JSON text")
	void map_in_a_block() {
		Broken.OrderBlocks broken = PlsqlPackages.create(Broken.OrderBlocks.class, dataSource);

		assertThatThrownBy(() -> broken.skuOf(Map.of("sku", "MOUSE-81")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-map"));
	}

	@Test
	@DisplayName("outputs besides :result, each a PlsqlOut at a single placeholder")
	void outputs() {
		// snippet: blocks/outputs-call
		ProfileBlocks blocks = PlsqlPackages.create(ProfileBlocks.class, dataSource);

		PlsqlOut<String> name = new PlsqlOut<>();
		PlsqlOut<LocalDate> bornOn = new PlsqlOut<>();
		blocks.profileOf(1, name, bornOn);

		name.get();     // "Ana Lima"
		bornOn.get();   // 1990-04-12
		// end-snippet

		assertThat(name.get()).isEqualTo("Ana Lima");
		assertThat(bornOn.get()).isEqualTo(LocalDate.of(1990, 4, 12));
		PlsqlOut<BigDecimal> total = new PlsqlOut<>();
		assertThat(blocks.withTax(new BigDecimal("100"), total)).isEqualTo("with tax");
		assertThat(total.get()).isEqualByComparingTo("110");
	}

	@Test
	@DisplayName("an output's placeholder used twice is refused before the call")
	void output_repeated() {
		Broken.TaxBlocks broken = PlsqlPackages.create(Broken.TaxBlocks.class, dataSource);

		assertThatThrownBy(() -> broken.withTax(PlsqlOut.of(new BigDecimal("100"))))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-output-repeated"));
	}

	@Test
	@DisplayName("a field of an output written is refused before the call")
	void output_reached_into() {
		Broken.MoveBlocks broken = PlsqlPackages.create(Broken.MoveBlocks.class, dataSource);

		assertThatThrownBy(() -> broken.moveTo(PlsqlOut.of(new Address("Rua A", "Natal", "59000-000"))))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-output-reached-into"));
	}

	@Test
	@DisplayName("an input written is refused before the call")
	void input_written() {
		Broken.PriceBlocks broken = PlsqlPackages.create(Broken.PriceBlocks.class, dataSource);

		assertThatThrownBy(() -> broken.withTax(new BigDecimal("100")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-input-written"));
	}

	@Test
	@DisplayName("a routine that takes a cursor is refused, and a block opens the cursor for it")
	void cursor_in() {
		Broken.OrderTotals broken = PlsqlPackages.create(Broken.OrderTotals.class, dataSource);
		assertThatThrownBy(() -> broken.totalOf(List.of(new OrderLine(1L, BigDecimal.ONE))))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), Broken.class),
						"anonymous-blocks.md#routine-cursor-in"));

		CursorIn.OrderTotals totals = PlsqlPackages.create(CursorIn.OrderTotals.class, dataSource);
		Orders orders = PlsqlPackages.create(Orders.class, dataSource);
		// a customer of its own: the orders of the others' tests would count too
		orders.placeOrder(701, new BigDecimal("10.00"), new PlsqlOut<>());
		orders.placeOrder(701, new BigDecimal("20.00"), new PlsqlOut<>());
		assertThat(totals.totalOfCustomer(701)).isEqualByComparingTo("30");
		assertThat(totals.totalOfLines(List.of(new OrderLine(1L, new BigDecimal("5")), new OrderLine(2L,
				new BigDecimal("7"))))).isEqualByComparingTo("12");
	}

	@Test
	@DisplayName("a parameter the block does not use is left out with @PlsqlTransient, and refused without it")
	void unused_parameter() {
		Unused.CustomerBlocks blocks = PlsqlPackages.create(Unused.CustomerBlocks.class, dataSource);
		assertThat(blocks.nameOf(1, Locale.ENGLISH)).isEqualTo("Ana Lima");

		Broken.CustomerBlocks broken = PlsqlPackages.create(Broken.CustomerBlocks.class, dataSource);
		assertThatThrownBy(() -> broken.nameOf(1, Locale.ENGLISH))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "anonymous-blocks.md#block-unused-parameter"));
	}
}
