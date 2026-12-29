package com.example.shop.blocks;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.PlsqlType;

/**
 * Anonymous blocks, for what has no {@code package.routine} shape: {@code DISCOUNT_T}'s member method, of
 * {@code V0_8__discount_type.sql} and {@code R__discount_t.sql}, a value built in PL/SQL, and a cursor over a query of
 * the block's own. An interface of blocks only needs neither {@code @PlsqlPackage} nor {@code @PlsqlSchema}, and the
 * starter registers it as any other.
 *
 * <p>Each {@code :name} is the Java parameter of that name, and {@code :result} the return value. A block has no
 * signature in the dictionary, so what it would say, the annotations say: {@code @PlsqlType} on a composite's class,
 * for one sent or returned, or on a collection's parameter, and {@code resultType} for a collection returned. A scalar
 * needs nothing, but may declare its Oracle type the same way, to have it checked and read by it.
 *
 * <p>More than one value comes back through {@code PlsqlOut} parameters, each written by the block at its own
 * placeholder: an empty one is an {@code OUT}, one made with {@code PlsqlOut.of(value)} an {@code IN OUT}, and a
 * {@code PlsqlOut<List<T>>} a cursor the block opens. Every parameter reaches the block, unless
 * {@code @PlsqlTransient} says the block leaves it out on purpose.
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

	/**
	 * Two outputs of one block, and no {@code :result}: the price after the discount and how much it took off, each a
	 * {@code PlsqlOut} the block writes at its placeholder. An output takes a single placeholder, so the inputs are read
	 * into variables first.
	 */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			  l_price    number := :price;
			  l_after    number := l_discount.applied_to(l_price);
			begin
			  :discounted := l_after;
			  :saved := l_price - l_after;
			end;
			""")
	void priceWith(Discount discount, BigDecimal price, PlsqlOut<BigDecimal> discounted, PlsqlOut<BigDecimal> saved);

	/**
	 * An {@code IN OUT}: a {@code PlsqlOut} made with {@code PlsqlOut.of(quantity)} sends the quantity received and gets
	 * back what {@code PRODUCTS_PKG.RESTOCK} leaves in it, the stock after, as the block hands it to the routine's
	 * {@code IN OUT}.
	 */
	@PlsqlBlock("begin products_pkg.restock(:productId, :quantity); end;")
	void restock(long productId, PlsqlOut<Integer> quantity);

	/**
	 * A cursor as an output: the block opens it with {@code OPEN :rows FOR}, and it is read whole into the
	 * {@code PlsqlOut<List<T>>} during the call, matched by column name, as a cursor returned is.
	 */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			  l_max      number := :maxPrice;
			begin
			  open :rows for
			    select p.sku, p.price, l_discount.applied_to(p.price) as discounted
			      from products p
			     where p.price <= l_max
			     order by p.sku;
			end;
			""")
	void pricesUpTo(Discount discount, BigDecimal maxPrice, PlsqlOut<List<DiscountedPrice>> rows);

	/**
	 * A parameter the block leaves out on purpose, {@code @PlsqlTransient}: the currency, which callers already pass and
	 * the block does not use yet. Its value reaches nothing, and nothing checks its type, which Penitent does not carry.
	 * Without the mark, the method is refused, before the call and by the validation at startup.
	 */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			begin
			  :result := l_discount.applied_to(:price);
			end;
			""")
	BigDecimal applyIn(Discount discount, BigDecimal price, @PlsqlTransient Currency currency);

	/**
	 * A scalar that declares its Oracle type, {@code @PlsqlType("VARCHAR2(20)")}, the type of the variable the block
	 * holds it in, {@code PRODUCTS.SKU}'s: a longer SKU is refused before the block runs, where PL/SQL would fail with
	 * {@code ORA-06502}. Without it, the {@code String} goes as text, and the block alone decides where it fits.
	 */
	@PlsqlBlock("""
			declare
			  l_discount discount_t := :discount;
			  l_sku      products.sku%type := :sku;
			  l_price    products.price%type;
			begin
			  select price into l_price from products where sku = l_sku;
			  :result := l_discount.applied_to(l_price);
			end;
			""")
	BigDecimal applyToSku(Discount discount, @PlsqlType("VARCHAR2(20)") String sku);

	/**
	 * A {@code :result} that declares its Oracle type, {@code resultType = "CLOB"}: registered and read as a
	 * {@code CLOB}, it comes back whole past the 32,767 bytes of a {@code VARCHAR2}, which a {@code String} is
	 * registered as otherwise. A price tag per copy, a line each.
	 */
	@PlsqlBlock(value = """
			declare
			  l_tag  varchar2(100);
			  l_tags clob;
			begin
			  select sku || ' ' || to_char(price, 'FM99990.00') || chr(10) into l_tag from products where sku = :sku;
			  for i in 1 .. :copies loop
			    l_tags := l_tags || l_tag;
			  end loop;
			  :result := l_tags;
			end;
			""", resultType = "CLOB")
	String priceTags(String sku, int copies);
}
