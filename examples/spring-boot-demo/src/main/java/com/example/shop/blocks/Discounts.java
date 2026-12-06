package com.example.shop.blocks;

import java.math.BigDecimal;
import java.util.List;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlType;

/**
 * Anonymous blocks, for what has no {@code package.routine} shape: {@code DISCOUNT_T}'s member method, of
 * {@code V0_8__discount_type.sql} and {@code R__discount_t.sql}, a value built in PL/SQL, and a cursor over a query of
 * the block's own. An interface of blocks only needs neither {@code @PlsqlPackage} nor {@code @PlsqlSchema}, and the
 * starter registers it as any other.
 *
 * <p>Each {@code :name} is the Java parameter of that name, and {@code :result} the return value. A block has no
 * signature in the dictionary, so what it would say, the annotations say: {@code @PlsqlType} on a composite's class,
 * for one sent or returned, or on a collection's parameter, and {@code resultType} for a collection returned.
 */
public interface Discounts {

	/** A member method, called on an instance: the discount comes in as a {@code DISCOUNT_T}, as its class declares. */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			begin
			  :result := l_discount.applied_to(:price);
			end;
			""")
	BigDecimal apply(Discount discount, BigDecimal price);

	/** An OBJECT built in PL/SQL, by the quantity: {@code :result} is a {@code DISCOUNT_T}, as its class declares. */
	@PlsqlBlock("""
			declare
			  l_quantity pls_integer := :quantity;
			begin
			  :result := case
			               when l_quantity >= 10 then discount_t(15, 50)
			               when l_quantity >= 5 then discount_t(10, 20)
			               else discount_t(0, null)
			             end;
			end;
			""")
	Discount forQuantity(int quantity);

	/** A collection built in PL/SQL, the SKUs at most at a price: {@code resultType} names it, {@code CODE_LIST_T}. */
	@PlsqlBlock(value = """
			declare
			  l_skus code_list_t;
			begin
			  select sku bulk collect into l_skus from products where price <= :maxPrice order by sku;
			  :result := l_skus;
			end;
			""", resultType = "CODE_LIST_T")
	List<String> skusUpTo(BigDecimal maxPrice);

	/**
	 * A cursor of the block's own, over the products given, each with its price after the discount: opened with
	 * {@code OPEN :result FOR}, which needs no {@code resultType}. A collection sent declares its Oracle type on the
	 * parameter, with {@code @PlsqlType}, the only place for it.
	 */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			  l_ids      id_list_t := :productIds;
			begin
			  open :result for
			    select p.sku, p.price, l_discount.applied_to(p.price) as discounted
			      from products p
			     where p.id in (select column_value from table(l_ids))
			     order by p.sku;
			end;
			""")
	List<DiscountedPrice> pricesWith(Discount discount, @PlsqlType("ID_LIST_T") List<Long> productIds);
}
