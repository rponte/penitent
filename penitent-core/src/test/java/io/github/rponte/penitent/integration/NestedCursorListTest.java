package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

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
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor's column that is itself a cursor, built with a {@code CURSOR(...)} expression, read into a {@code List}
 * (#121): each child row mapped as a cursor's rows are, read while its parent row is current and closed once read.
 * Any other Java type is refused before any row is read (#389).
 */
class NestedCursorListTest extends OracleIntegrationTest {

	private static BigDecimal n(int value) {
		return BigDecimal.valueOf(value);
	}

	public record Item(BigDecimal n) {
	}

	public record Order(BigDecimal id, List<Item> items) {
	}

	public static class OrderBean {
		private BigDecimal id;
		private List<Item> items;

		public BigDecimal getId() {
			return id;
		}

		public void setId(BigDecimal id) {
			this.id = id;
		}

		public List<Item> getItems() {
			return items;
		}

		public void setItems(List<Item> items) {
			this.items = items;
		}
	}

	/** A one-column child, read into a list of a scalar. */
	public record OrderOfNumbers(BigDecimal id, List<Integer> items) {
	}

	public record OrderWithNotes(BigDecimal id, List<Item> items, List<String> notes) {
	}

	public record Customer(BigDecimal id, List<Order> orders) {
	}

	public record TypedItem(LocalDateTime at, String body, LocalDate day) {
	}

	public record TypedOrder(BigDecimal id, List<TypedItem> items) {
	}

	public record FlagItem(Boolean flag) {
	}

	public record FlagOrder(BigDecimal id, List<FlagItem> items) {
	}

	/** A child row type with a property no child column has. */
	public record ItemWithExtra(BigDecimal n, String extra) {
	}

	public record OrderWithExtra(BigDecimal id, List<ItemWithExtra> items) {
	}

	public record ItemAsDate(LocalDate n) {
	}

	public record OrderOfDates(BigDecimal id, List<ItemAsDate> items) {
	}

	public record OrderAsObject(BigDecimal id, Object items) {
	}

	public record OrderAsResultSet(BigDecimal id, ResultSet items) {
	}

	public record OrderAsText(BigDecimal id, String items) {
	}

	public record OrderAsSet(BigDecimal id, Set<Item> items) {
	}

	@SuppressWarnings("rawtypes")
	public record OrderAsRawList(BigDecimal id, List items) {
	}

	@PlsqlPackage("FIXTURE_NESTED_LISTS")
	interface Orders {
		List<Order> orders();

		@PlsqlRoutine("ORDERS")
		List<OrderBean> asBeans();

		@PlsqlRoutine("ORDERS")
		List<OrderOfNumbers> asNumbers();

		void outOrders(PlsqlOut<List<Order>> pOrders);

		List<Order> noOrders();

		List<OrderWithNotes> twoLists();

		List<Customer> customers();

		@PlsqlRoutine("FAILING")
		List<Order> failing();

		List<TypedOrder> typed();

		List<Order> manyOrders(int pCount);

		@PlsqlBlock("begin open :result for select o.id, cursor(select o.id * 10 + l.n as n from (select level as n"
				+ " from dual connect by level <= 2) l where l.n <= mod(o.id, 3) order by l.n) as items from (select"
				+ " level as id from dual connect by level <= 3) o order by o.id; end;")
		List<Order> fromBlock();
	}

	interface Flags {
		@PlsqlBlock("begin open :result for select 1 as id, cursor(select true as flag from dual union all select"
				+ " false from dual union all select cast(null as boolean) from dual) as items from dual; end;")
		List<FlagOrder> orders();
	}

	@PlsqlPackage("FIXTURE_NESTED_LISTS")
	interface Wrong {
		@PlsqlRoutine("ORDERS")
		List<OrderWithExtra> withExtra();

		@PlsqlRoutine("ORDERS")
		List<OrderOfDates> asDates();

		@PlsqlRoutine("ORDERS")
		List<OrderAsObject> asObject();

		@PlsqlRoutine("ORDERS")
		List<OrderAsResultSet> asResultSet();

		@PlsqlRoutine("ORDERS")
		List<OrderAsText> asText();

		@PlsqlRoutine("ORDERS")
		List<OrderAsSet> asSet();

		@PlsqlRoutine("ORDERS")
		List<OrderAsRawList> asRawList();

		@PlsqlRoutine("NO_ORDERS")
		List<OrderAsObject> noOrdersAsObject();
	}

	private static final List<Order> ORDERS = List.of(new Order(n(1), List.of(new Item(n(11)))),
			new Order(n(2), List.of(new Item(n(21)), new Item(n(22)))), new Order(n(3), List.of()));

	private static Orders orders() {
		return PlsqlPackages.create(Orders.class, DATA_SOURCE);
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	@Nested
	@DisplayName("Read into a List")
	class Read {

		@Test
		@DisplayName("parents with one child, two and none, each list its parent's: an empty one is an empty list")
		void record() {
			assertThat(orders().orders()).isEqualTo(ORDERS);
		}

		@Test
		@DisplayName("a JavaBean's property")
		void bean() {
			List<OrderBean> beans = orders().asBeans();

			assertThat(beans).extracting(OrderBean::getId).containsExactly(n(1), n(2), n(3));
			assertThat(beans).extracting(OrderBean::getItems).containsExactly(ORDERS.get(0).items(),
					ORDERS.get(1).items(), List.of());
		}

		@Test
		@DisplayName("a one-column child into a list of a scalar")
		void scalar() {
			assertThat(orders().asNumbers()).containsExactly(new OrderOfNumbers(n(1), List.of(11)),
					new OrderOfNumbers(n(2), List.of(21, 22)), new OrderOfNumbers(n(3), List.of()));
		}

		@Test
		@DisplayName("an OUT cursor, a block's, and an empty parent")
		void places() {
			PlsqlOut<List<Order>> out = new PlsqlOut<>();
			orders().outOrders(out);

			assertThat(out.get()).isEqualTo(ORDERS);
			assertThat(orders().fromBlock()).isEqualTo(ORDERS);
			assertThat(orders().noOrders()).isEmpty();
		}

		@Test
		@DisplayName("two cursor columns in one row")
		void two_columns() {
			assertThat(orders().twoLists()).containsExactly(
					new OrderWithNotes(n(1), List.of(new Item(n(11))), List.of("note 1")),
					new OrderWithNotes(n(2), List.of(new Item(n(21)), new Item(n(22))), List.of("note 2")));
		}

		@Test
		@DisplayName("two levels: a child with a cursor column of its own")
		void two_levels() {
			assertThat(orders().customers()).containsExactly(
					new Customer(n(1), List.of(new Order(n(1), List.of(new Item(n(11)))))),
					new Customer(n(2), List.of(new Order(n(1), List.of(new Item(n(11)))),
							new Order(n(2), List.of(new Item(n(21)), new Item(n(22)))))));
		}

		@Test
		@DisplayName("a TIMESTAMP, a CLOB and a DATE in a child row, converted as a cursor's columns are")
		void types() {
			TypedItem item = orders().typed().get(0).items().get(0);

			assertThat(item.at()).isEqualTo(LocalDateTime.of(2026, 12, 10, 10, 20, 30, 123456000));
			assertThat(item.body()).hasSize(5000).startsWith("xxx").endsWith("yyy");
			assertThat(item.day()).isEqualTo(LocalDate.of(2026, 12, 10));
		}

		@Test
		@DisplayName("a BOOLEAN in a child row, on 23ai and later with driver 23")
		void bool() {
			assumeSqlBoolean();
			assumeTrue(new oracle.jdbc.OracleDriver().getMajorVersion() >= 23,
					"a BOOLEAN column breaks the connection of a driver before 23");

			assertThat(PlsqlPackages.create(Flags.class, DATA_SOURCE).orders()).containsExactly(new FlagOrder(n(1),
					List.of(new FlagItem(true), new FlagItem(false), new FlagItem(null))));
		}

		@Test
		@DisplayName("more parents than OPEN_CURSORS, each child read and closed")
		void many() {
			List<Order> many = orders().manyOrders(1200);

			assertThat(many).hasSize(1200);
			assertThat(many.get(1199)).isEqualTo(new Order(n(1200), List.of(new Item(n(12001)), new Item(n(12002)))));
		}

		@Test
		@DisplayName("one session, read again and again: no cursor is left behind")
		void again() throws Exception {
			try (java.sql.Connection connection = DATA_SOURCE.getConnection()) {
				Orders orders = PlsqlPackages.using(orders(), connection);
				for (int i = 0; i < 3; i++) {
					assertThat(orders.manyOrders(1200)).hasSize(1200);
				}
				assertThat(orders.orders()).isEqualTo(ORDERS);
			}
		}
	}

	@Nested
	@DisplayName("Failures")
	class Failures {

		@Test
		@DisplayName("a child that fails while read, ORA-01476: the call fails, the connection goes back to the pool")
		void child_fails() {
			try (HikariDataSource pool = newPool()) {
				pool.setMaximumPoolSize(1);
				Orders orders = PlsqlPackages.create(Orders.class, pool);
				for (int i = 0; i < 3; i++) {
					Throwable thrown = catchThrowable(orders::failing);
					assertThat(thrown).isInstanceOf(PlsqlExecutionException.class).hasMessageContaining("ORA-01476");
				}
				assertThat(orders.orders()).isEqualTo(ORDERS);
				assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
			}
		}

		@Test
		@DisplayName("a child row type that does not match, or a child value that does not convert: the refusal names the"
				+ " parent's column and the child's")
		void child_refused() {
			assertThat(refusal(PlsqlPackages.create(Wrong.class, DATA_SOURCE)::withExtra))
					.contains("OrderWithExtra.items: cursor column ITEMS: ItemWithExtra has a property that no column"
							+ " of the cursor has: [ItemWithExtra.extra]");
			assertThat(refusal(PlsqlPackages.create(Wrong.class, DATA_SOURCE)::asDates))
					.endsWith("cursor column ITEMS: ItemAsDate.n: cursor column N is a NUMBER, which takes a number, and a"
							+ " LocalDate is not one: declare BigDecimal, Long or Integer, or a converter with @PlsqlConvert"
							+ " whose database type is one of them");
		}

		@Test
		@DisplayName("any other type than a List of a type, before any row: an Object, a ResultSet, a String, a Set,"
				+ " a raw List, the cursor empty or not")
		void other_types() {
			Wrong wrong = PlsqlPackages.create(Wrong.class, DATA_SOURCE);
			String way = "is a nested cursor, CURSOR(...), which Penitent reads only into a List: declare it as a List"
					+ " of a record, a JavaBean or a scalar, its rows mapped as a cursor's are";

			assertThat(refusal(wrong::asObject)).contains("OrderAsObject.items: cursor column ITEMS " + way);
			assertThat(refusal(wrong::asResultSet)).contains("OrderAsResultSet.items: cursor column ITEMS " + way);
			assertThat(refusal(wrong::asText)).contains("OrderAsText.items: cursor column ITEMS " + way);
			assertThat(refusal(wrong::asSet)).contains("OrderAsSet.items: cursor column ITEMS " + way);
			assertThat(refusal(wrong::asRawList)).contains("OrderAsRawList.items: cursor column ITEMS " + way);
			assertThat(refusal(wrong::noOrdersAsObject)).contains("OrderAsObject.items: cursor column ITEMS " + way);
		}
	}
}
