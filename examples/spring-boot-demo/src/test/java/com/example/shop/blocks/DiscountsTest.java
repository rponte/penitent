package com.example.shop.blocks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 7, anonymous blocks: {@link Discounts} calls {@code DISCOUNT_T}'s member method, builds an OBJECT and a
 * collection in PL/SQL, and opens a cursor of its own, each from a block. Each test creates what it needs, and its
 * transaction is rolled back at its end.
 */
@DemoTest
@Transactional
@DisplayName("Anonymous blocks: a member method, values built in PL/SQL and a cursor of its own, with @PlsqlBlock")
class DiscountsTest {

	@Autowired Discounts discounts;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSource dataSource;

	@Test
	@DisplayName("an OBJECT's member method, on an instance sent as the type its class declares with @PlsqlType")
	void a_member_method() {
		// arrange
		Discount tenPercentUpTo15 = new Discount(new BigDecimal("10"), new BigDecimal("15.00"));

		// act
		BigDecimal onACheapOne = discounts.apply(tenPercentUpTo15, new BigDecimal("100.00"));
		BigDecimal onADearOne = discounts.apply(tenPercentUpTo15, new BigDecimal("300.00"));

		// assert
		assertThat(onACheapOne).isEqualByComparingTo("90.00");
		assertThat(onADearOne).as("at most 15.00 off").isEqualByComparingTo("285.00");
	}

	@Test
	@DisplayName("an OBJECT built in PL/SQL, read into a record as its class declares it; a NULL attribute as null")
	void an_object_built_in_the_block() {
		// act
		Discount forTwelve = discounts.forQuantity(12);
		Discount forOne = discounts.forQuantity(1);

		// assert
		assertThat(forTwelve.percentOff()).isEqualByComparingTo("15");
		assertThat(forTwelve.maxAmount()).isEqualByComparingTo("50");
		assertThat(forOne.percentOff()).isEqualByComparingTo("0");
		assertThat(forOne.maxAmount()).isNull();
	}

	@Test
	@DisplayName("a collection built in PL/SQL, read into a List as resultType declares it")
	void a_collection_built_in_the_block() {
		// arrange
		productWith("CABLE-71", "15.00");
		productWith("ADAPTER-71", "9.90");
		productWith("MONITOR-71", "899.00");
		List<String> expected = jdbc.queryForList("SELECT sku FROM products WHERE price <= 15 ORDER BY sku",
				String.class);

		// act
		List<String> skus = discounts.skusUpTo(new BigDecimal("15.00"));

		// assert
		assertThat(skus).isEqualTo(expected).contains("ADAPTER-71", "CABLE-71").doesNotContain("MONITOR-71");
	}

	@Test
	@DisplayName("a cursor the block opens over a query of its own, with a collection sent as @PlsqlType declares it")
	void a_cursor_of_its_own() {
		// arrange
		long mouse = productWith("MOUSE-72", "49.90");
		long monitor = productWith("MONITOR-72", "899.00");
		productWith("CABLE-72", "15.00");
		Discount tenPercentUpTo50 = new Discount(new BigDecimal("10"), new BigDecimal("50.00"));

		// act
		List<DiscountedPrice> prices = discounts.pricesWith(tenPercentUpTo50, List.of(mouse, monitor));

		// assert
		assertThat(prices).extracting(DiscountedPrice::sku).containsExactly("MONITOR-72", "MOUSE-72");
		assertThat(prices.get(0).price()).isEqualByComparingTo("899.00");
		assertThat(prices.get(0).discounted()).as("at most 50.00 off").isEqualByComparingTo("849.00");
		assertThat(prices.get(1).price()).isEqualByComparingTo("49.90");
		assertThat(prices.get(1).discounted()).isEqualByComparingTo("44.91");
	}

	@Test
	@DisplayName("a collection sent without @PlsqlType is refused before the call, saying what to add")
	void a_collection_without_its_type() {
		// arrange
		Untyped untyped = SpringPlsqlPackages.create(Untyped.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> untyped.count(List.of(1L, 2L)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("count(List): parameter productIds is a List; in a block, declare its Oracle type with"
						+ " @PlsqlType, as in @PlsqlType(\"NAME_LIST_T\")");
	}

	@Test
	@DisplayName("two outputs of one block, each a PlsqlOut at its placeholder, without :result")
	void two_outputs() {
		// arrange
		Discount tenPercentUpTo15 = new Discount(new BigDecimal("10"), new BigDecimal("15.00"));
		PlsqlOut<BigDecimal> discounted = new PlsqlOut<>();
		PlsqlOut<BigDecimal> saved = new PlsqlOut<>();

		// act
		discounts.priceWith(tenPercentUpTo15, new BigDecimal("300.00"), discounted, saved);

		// assert
		assertThat(discounted.get()).isEqualByComparingTo("285.00");
		assertThat(saved.get()).as("at most 15.00 off").isEqualByComparingTo("15.00");
	}

	@Test
	@DisplayName("an IN OUT, a PlsqlOut made with of(value), handed by the block to a routine's IN OUT")
	void an_in_out() {
		// arrange
		long cable = productWith("CABLE-73", "15.00");
		jdbc.update("UPDATE products SET stock = 4 WHERE id = ?", cable);
		PlsqlOut<Integer> quantity = PlsqlOut.of(6);

		// act
		discounts.restock(cable, quantity);

		// assert
		assertThat(quantity.get()).as("the stock after: the 6 received on top of 4").isEqualTo(10);
	}

	@Test
	@DisplayName("a cursor the block opens into a PlsqlOut of a list, with OPEN :rows FOR")
	void a_cursor_as_an_output() {
		// arrange
		productWith("CABLE-74", "15.00");
		productWith("MONITOR-74", "899.00");
		Discount tenPercent = new Discount(new BigDecimal("10"), null);
		PlsqlOut<List<DiscountedPrice>> rows = new PlsqlOut<>();

		// act
		discounts.pricesUpTo(tenPercent, new BigDecimal("15.00"), rows);

		// assert
		assertThat(rows.get()).extracting(DiscountedPrice::sku).contains("CABLE-74").doesNotContain("MONITOR-74");
		DiscountedPrice cable = rows.get().stream().filter(p -> p.sku().equals("CABLE-74")).findFirst().orElseThrow();
		assertThat(cable.discounted()).isEqualByComparingTo("13.50");
	}

	@Test
	@DisplayName("a parameter the block leaves out on purpose, @PlsqlTransient, of a type Penitent does not carry")
	void a_parameter_left_out_on_purpose() {
		// arrange
		Discount tenPercent = new Discount(new BigDecimal("10"), null);

		// act
		BigDecimal applied = discounts.applyIn(tenPercent, new BigDecimal("100.00"), Currency.getInstance("BRL"));

		// assert
		assertThat(applied).isEqualByComparingTo("90.00");
	}

	@Test
	@DisplayName("without @PlsqlTransient, a parameter the block leaves out is refused before the call")
	void a_parameter_left_out_refused() {
		// arrange
		Forgotten forgotten = SpringPlsqlPackages.create(Forgotten.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> forgotten.applyIn(new Discount(new BigDecimal("10"), null), new BigDecimal("100.00"),
				Currency.getInstance("BRL")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter currency matches no placeholder of the block")
				.hasMessageContaining("or mark it @PlsqlTransient if the block is meant to leave it out");
	}

	@Test
	@DisplayName("a scalar declared VARCHAR2(20) with @PlsqlType is checked by it: a longer SKU refused before the call")
	void a_scalar_with_its_declared_type() {
		// arrange
		productWith("MOUSE-21", "50.00");
		Discount tenPercent = new Discount(new BigDecimal("10"), null);

		// act
		BigDecimal applied = discounts.applyToSku(tenPercent, "MOUSE-21");

		// assert
		assertThat(applied).isEqualByComparingTo("45.00");
		assertThatThrownBy(() -> discounts.applyToSku(tenPercent, "MOUSE-21-WIRELESS-BLACK"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("applyToSku(Discount, String): :sku of the block of Discounts.applyToSku is a VARCHAR2(20 BYTE),"
						+ " and the value has 23 bytes in the database's character set, more than it holds: shorten it in"
						+ " Java, as the block expects, or declare it longer");
	}

	@Test
	@DisplayName("a :result declared a CLOB with resultType comes back whole, past a VARCHAR2's 32,767 bytes")
	void a_result_with_its_declared_type() {
		// arrange
		productWith("KEYB-21", "129.00");

		// act
		String tags = discounts.priceTags("KEYB-21", 3_000);

		// assert: "KEYB-21 129.00\n", 15 characters a copy
		assertThat(tags).hasSize(45_000).startsWith("KEYB-21 129.00\nKEYB-21 129.00\n");
	}

	/** A product at a price, its name its SKU; its id. */
	private long productWith(String sku, String price) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, ?)", sku, sku, new BigDecimal(price));
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
	}

	/**
	 * A block that leaves a parameter out without saying so. Nested, so that the starter does not register it, nor
	 * validate it at startup, which would stop the application.
	 */
	interface Forgotten {

		@PlsqlBlock("declare l_discount discount_t := :discount; begin :result := l_discount.applied_to(:price); end;")
		BigDecimal applyIn(Discount discount, BigDecimal price, Currency currency);
	}

	/**
	 * A block that forgot to say which collection it sends. Nested, so that the starter does not register it, nor
	 * validate it at startup.
	 */
	interface Untyped {

		@PlsqlBlock("declare l id_list_t := :productIds; begin :result := l.count; end;")
		int count(List<Long> productIds);
	}
}
