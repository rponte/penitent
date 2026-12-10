package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor's column that is itself a cursor, built with a {@code CURSOR(...)} expression, which Penitent does not read
 * yet (#121), refused clearly in every place a cursor is read, before any row (#389). Before, an {@code Object} or a
 * {@code ResultSet} got the driver's own {@code ResultSet}, closed by the time the call returned, and any other type
 * was refused naming a JDK proxy, not the nested cursor.
 */
class NestedCursorRefusalTest extends OracleIntegrationTest {

	private static final BigDecimal ONE = BigDecimal.ONE;
	private static final BigDecimal TWO = BigDecimal.valueOf(2);

	public record Item(BigDecimal n) {
	}

	public record Order(BigDecimal id, List<Item> items) {
	}

	public record OrderAsObject(BigDecimal id, Object items) {
	}

	public record OrderAsResultSet(BigDecimal id, ResultSet items) {
	}

	public record OrderAsText(BigDecimal id, String items) {
	}

	public static class OrderBean {
		private BigDecimal id;
		private Object items;

		public BigDecimal getId() {
			return id;
		}

		public void setId(BigDecimal id) {
			this.id = id;
		}

		public Object getItems() {
			return items;
		}

		public void setItems(Object items) {
			this.items = items;
		}
	}

	/** The order without its items, which the record leaves out: a column no property claims is not read. */
	public record OrderId(BigDecimal id) {
	}

	public record OrderItem(BigDecimal orderId, BigDecimal n) {
	}

	/** A JavaBean of the order without its items. */
	public static class OrderIdBean {
		private BigDecimal id;

		public BigDecimal getId() {
			return id;
		}

		public void setId(BigDecimal id) {
			this.id = id;
		}
	}

	/** More orders than OPEN_CURSORS, the items left out, in every place a cursor is read (#401). */
	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface ManyIds {
		@PlsqlRoutine("MANY_ORDERS")
		List<OrderIdBean> asBeans(int pCount);

		void outManyOrders(int pCount, PlsqlOut<List<OrderId>> pOrders);

		@PlsqlBlock("begin open :result for select level as id, cursor(select level as n from dual connect by level"
				+ " <= 2) as items, cursor(select 1 as m from dual) as more from dual connect by level <= :count; end;")
		List<OrderId> fromBlock(int count);
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface Orders {
		List<Order> orders();
	}

	interface Blocks {
		@PlsqlBlock("begin open :result for select 1 as id, cursor(select 1 as n from dual) as items from dual; end;")
		List<OrderAsObject> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface WaysOut {
		List<OrderItem> orderItems();
	}

	interface BlockWaysOut {
		@PlsqlBlock("begin open :result for select o.id, (select json_arrayagg(json_object('n' value i.n) order by"
				+ " i.n returning clob) from (select level as n from dual connect by level <= 2) i) as items from"
				+ " (select level as id from dual connect by level <= 2) o order by o.id; end;")
		List<OrderAsText> orders();
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	private static void refusedNamingItems(String message, String what) {
		assertThat(message)
				.contains(what + " is a nested cursor, CURSOR(...), which Penitent does not read yet")
				.contains("a cursor of their own")
				.doesNotContain("Proxy")
				.doesNotContain("ResultSet@");
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface AsObject {
		List<OrderAsObject> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface AsResultSet {
		List<OrderAsResultSet> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface AsText {
		List<OrderAsText> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface AsBean {
		List<OrderBean> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface AsIds {
		List<OrderId> orders();

		List<OrderId> manyOrders(int pCount);
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface ItemsOnly {
		List<Object> itemsOnly();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface ItemsOnlyAsResultSet {
		@PlsqlRoutine("ITEMS_ONLY")
		List<ResultSet> items();
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface Out {
		void outOrders(PlsqlOut<List<OrderAsObject>> pOrders);
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface Empty {
		List<OrderAsObject> noOrders();
	}

	@Nested
	@DisplayName("A record's or a JavaBean's property: refused naming the column, whatever its type")
	class Property {

		@Test
		@DisplayName("an Object and a ResultSet, which got the driver's closed ResultSet")
		void leaked() {
			refusedNamingItems(refusal(PlsqlPackages.create(AsObject.class, DATA_SOURCE)::orders),
					"OrderAsObject.items: cursor column ITEMS");
			refusedNamingItems(refusal(PlsqlPackages.create(AsResultSet.class, DATA_SOURCE)::orders),
					"OrderAsResultSet.items: cursor column ITEMS");
			refusedNamingItems(refusal(PlsqlPackages.create(AsBean.class, DATA_SOURCE)::orders),
					"OrderBean.items: cursor column ITEMS");
		}

		@Test
		@DisplayName("a List and a String, refused naming a JDK proxy")
		void unclear() {
			refusedNamingItems(refusal(PlsqlPackages.create(Orders.class, DATA_SOURCE)::orders),
					"Order.items: cursor column ITEMS");
			refusedNamingItems(refusal(PlsqlPackages.create(AsText.class, DATA_SOURCE)::orders),
					"OrderAsText.items: cursor column ITEMS");
		}

		@Test
		@DisplayName("a column no property claims is left alone, as any other")
		void unclaimed() {
			assertThat(PlsqlPackages.create(AsIds.class, DATA_SOURCE).orders())
					.containsExactly(new OrderId(ONE), new OrderId(TWO));
		}
		/**
		 * Each row opens its nested cursor on the server, read or not, and it stays open until it is closed or the
		 * parent is: left alone, more rows than {@code OPEN_CURSORS}, 300 on the gvenzl images, 1000 on adb-free and 50
		 * by Oracle's default, failed with {@code ORA-01000} (#121).
		 */
		@Test
		@DisplayName("a column no property claims, over more rows than OPEN_CURSORS: each row's cursor is closed")
		void unclaimed_many() {
			List<OrderId> ids = PlsqlPackages.create(AsIds.class, DATA_SOURCE).manyOrders(1200);

			assertThat(ids).hasSize(1200);
			assertThat(ids.get(1199)).isEqualTo(new OrderId(BigDecimal.valueOf(1200)));
		}

		@Test
		@DisplayName("a column no property claims, over more rows than OPEN_CURSORS: a JavaBean, an OUT, a block's"
				+ " with two such columns")
		void unclaimed_many_everywhere() {
			ManyIds many = PlsqlPackages.create(ManyIds.class, DATA_SOURCE);

			List<OrderIdBean> beans = many.asBeans(1200);
			PlsqlOut<List<OrderId>> out = new PlsqlOut<>();
			many.outManyOrders(1200, out);
			List<OrderId> fromBlock = many.fromBlock(1200);

			assertThat(beans).hasSize(1200);
			assertThat(beans.get(1199).getId()).isEqualByComparingTo("1200");
			assertThat(out.get()).hasSize(1200);
			assertThat(fromBlock).hasSize(1200).last().isEqualTo(new OrderId(BigDecimal.valueOf(1200)));
		}

		@Test
		@DisplayName("after more rows than OPEN_CURSORS, the connection goes on: the session's cursors were closed")
		void unclaimed_many_then_again() throws Exception {
			try (java.sql.Connection connection = DATA_SOURCE.getConnection()) {
				AsIds ids = PlsqlPackages.using(PlsqlPackages.create(AsIds.class, DATA_SOURCE), connection);
				for (int i = 0; i < 3; i++) {
					assertThat(ids.manyOrders(1200)).hasSize(1200);
				}
				assertThat(ids.orders()).containsExactly(new OrderId(ONE), new OrderId(TWO));
			}
		}

	}

	@Nested
	@DisplayName("Every place a cursor is read")
	class Places {

		@Test
		@DisplayName("a one-column cursor, read as Object or as ResultSet")
		void one_column() {
			refusedNamingItems(refusal(PlsqlPackages.create(ItemsOnly.class, DATA_SOURCE)::itemsOnly),
					"cursor column ITEMS");
			refusedNamingItems(refusal(PlsqlPackages.create(ItemsOnlyAsResultSet.class, DATA_SOURCE)::items),
					"cursor column ITEMS");
		}

		@Test
		@DisplayName("an OUT cursor, whose PlsqlOut keeps its value")
		void out() {
			PlsqlOut<List<OrderAsObject>> out = PlsqlOut.of(List.of());
			refusedNamingItems(refusal(() -> {
				PlsqlPackages.create(Out.class, DATA_SOURCE).outOrders(out);
				return null;
			}), "OrderAsObject.items: cursor column ITEMS");
			assertThat(out.get()).isEmpty();
		}

		@Test
		@DisplayName("a block's cursor")
		void block() {
			refusedNamingItems(refusal(PlsqlPackages.create(Blocks.class, DATA_SOURCE)::orders),
					"OrderAsObject.items: cursor column ITEMS");
		}

		@Test
		@DisplayName("an empty cursor, refused all the same, by its columns")
		void empty() {
			refusedNamingItems(refusal(PlsqlPackages.create(Empty.class, DATA_SOURCE)::noOrders),
					"OrderAsObject.items: cursor column ITEMS");
		}

		@Test
		@DisplayName("the connection goes back to the pool")
		void pool() {
			try (HikariDataSource pool = newPool()) {
				pool.setMaximumPoolSize(1);
				AsObject orders = PlsqlPackages.create(AsObject.class, pool);
				for (int i = 0; i < 3; i++) {
					refusedNamingItems(refusal(orders::orders), "OrderAsObject.items: cursor column ITEMS");
				}
				assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
			}
		}
	}

	@Nested
	@DisplayName("The ways out the refusal points to")
	class WayOut {

		@Test
		@DisplayName("the child rows in a cursor of their own, joined to their parent's key")
		void own_cursor() {
			assertThat(PlsqlPackages.create(WaysOut.class, DATA_SOURCE).orderItems()).containsExactly(
					new OrderItem(ONE, ONE), new OrderItem(ONE, TWO),
					new OrderItem(TWO, ONE), new OrderItem(TWO, TWO));
		}

		@Test
		@DisplayName("the child rows aggregated as JSON text")
		void json() {
			assertThat(PlsqlPackages.create(BlockWaysOut.class, DATA_SOURCE).orders()).containsExactly(
					new OrderAsText(ONE, "[{\"n\":1},{\"n\":2}]"),
					new OrderAsText(TWO, "[{\"n\":1},{\"n\":2}]"));
		}
	}
}
