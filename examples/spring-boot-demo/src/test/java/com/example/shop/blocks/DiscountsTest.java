package com.example.shop.blocks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlBlock;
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
	@DisplayName("an OBJECT built in PL/SQL, read into a record as resultType declares it; a NULL attribute as null")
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

	/** A product at a price, its name its SKU; its id. */
	private long productWith(String sku, String price) {
		jdbc.update("INSERT INTO products (sku, name, price) VALUES (?, ?, ?)", sku, sku, new BigDecimal(price));
		return jdbc.queryForObject("SELECT id FROM products WHERE sku = ?", Long.class, sku);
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
