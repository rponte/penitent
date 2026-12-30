package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor with nested cursor columns no property reads, of more rows than Oracle's default {@code OPEN_CURSORS}, 50,
 * set for the instance while this class runs (#401). Before, about 30 rows: each row opens its nested cursors on the
 * server, read or not, and with driver 23 against 21c and later its fetch size tuning held them even closed. The
 * Autonomous image does not let the limit change, {@code ORA-01031}: there these tests do not run, and the CI's other
 * images, at 300, still prove the closing, in {@link NestedCursorRefusalTest}.
 */
@InstanceWide
class NestedCursorOpenCursorsTest extends OracleIntegrationTest {

	private static String before;
	private static HikariDataSource pool;

	public record OrderId(BigDecimal id) {
	}

	public static class OrderIdBean {
		private BigDecimal id;

		public BigDecimal getId() {
			return id;
		}

		public void setId(BigDecimal id) {
			this.id = id;
		}
	}

	@PlsqlPackage("FIXTURE_NESTED_CURSOR")
	interface Orders {
		List<OrderId> manyOrders(int pCount);

		@PlsqlRoutine("MANY_ORDERS")
		List<OrderIdBean> asBeans(int pCount);

		void outManyOrders(int pCount, PlsqlOut<List<OrderId>> pOrders);

		@PlsqlBlock("begin open :result for select level as id, cursor(select level as n from dual connect by level"
				+ " <= 2) as items, cursor(select 1 as m from dual) as more from dual connect by level <= :count; end;")
		List<OrderId> twoColumns(int count);
	}

	public record Item(BigDecimal n) {
	}

	public record Order(BigDecimal id, List<Item> items) {
	}

	/** The nested cursors read into a List (#121). */
	@PlsqlPackage("FIXTURE_NESTED_LISTS")
	interface Lists {
		List<Order> manyOrders(int pCount);

		@PlsqlBlock("begin open :result for select level as id, cursor(select level as n from dual connect by level"
				+ " <= 2) as items, cursor(select 1 as m from dual) as more from dual connect by level <= :count; end;")
		List<Order> oneReadOneNot(int count);
	}

	@BeforeAll
	static void lowerTheLimit() throws SQLException {
		try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
			String current;
			try (ResultSet rs = statement.executeQuery("select value from v$parameter where name = 'open_cursors'")) {
				rs.next();
				current = rs.getString(1);
			}
			try {
				statement.execute("alter system set open_cursors = 50 scope = memory");
			} catch (SQLException e) {
				assumeTrue(false, "OPEN_CURSORS cannot change here: " + e.getMessage());
			}
			// restored after, only once changed: the Autonomous image refuses both
			before = current;
		}
		// sessions of their own, opened under the new limit
		pool = newPool();
	}

	@AfterAll
	static void restoreTheLimit() throws SQLException {
		if (pool != null) {
			pool.close();
		}
		if (before != null) {
			try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
				statement.execute("alter system set open_cursors = " + before + " scope = memory");
			}
		}
	}

	@Test
	@DisplayName("a function's cursor of 1200 rows, a record and a JavaBean, each row's nested cursor left out")
	void function() {
		Orders orders = PlsqlPackages.create(Orders.class, pool);

		assertThat(orders.manyOrders(1200)).hasSize(1200).last().isEqualTo(new OrderId(BigDecimal.valueOf(1200)));
		assertThat(orders.asBeans(1200)).hasSize(1200);
	}

	@Test
	@DisplayName("an OUT cursor of 1200 rows, and a block's with two nested cursor columns")
	void out_and_block() {
		Orders orders = PlsqlPackages.create(Orders.class, pool);
		PlsqlOut<List<OrderId>> out = new PlsqlOut<>();

		orders.outManyOrders(1200, out);

		assertThat(out.get()).hasSize(1200);
		assertThat(orders.twoColumns(1200)).hasSize(1200);
	}

	@Test
	@DisplayName("a pool that fetches 100 rows at a time: refused at the first fetch, saying so (#407)")
	void prefetch_past_the_limit() {
		try (HikariDataSource prefetching = newPool()) {
			prefetching.addDataSourceProperty("oracle.jdbc.defaultRowPrefetch", "100");
			Orders orders = PlsqlPackages.create(Orders.class, prefetching);

			assertThatThrownBy(() -> orders.manyOrders(1200))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessage("manyOrders(int): a cursor of OrderId has a column that is a nested cursor, [ITEMS],"
							+ " CURSOR(...), which no property reads: the database opens one for each row it sends,"
							+ " and this cursor fetches 100 rows at a time, so about 100 open at once, past the"
							+ " session's OPEN_CURSORS, the database's limit, ORA-01000, after 0 rows. Leave the"
							+ " column out of the cursor, aggregate its rows, as with JSON_ARRAYAGG, and read the text"
							+ " as a String or a PlsqlJson, or fetch fewer rows at a time, as with a lower"
							+ " oracle.jdbc.defaultRowPrefetch");
		}
	}

	@Test
	@DisplayName("nested cursors read into a List, 1200 rows: each read and closed; one read, one not, in a row")
	void read() {
		Lists lists = PlsqlPackages.create(Lists.class, pool);

		assertThat(lists.manyOrders(1200)).hasSize(1200).last().isEqualTo(new Order(BigDecimal.valueOf(1200),
				List.of(new Item(BigDecimal.valueOf(12001)), new Item(BigDecimal.valueOf(12002)))));
		assertThat(lists.oneReadOneNot(1200)).hasSize(1200).last().isEqualTo(new Order(BigDecimal.valueOf(1200),
				List.of(new Item(BigDecimal.ONE), new Item(BigDecimal.valueOf(2)))));
	}

	@Test
	@DisplayName("nested cursors read into a List, a pool that fetches 100 rows at a time: refused at the first fetch,"
			+ " saying so")
	void read_prefetch_past_the_limit() {
		try (HikariDataSource prefetching = newPool()) {
			prefetching.addDataSourceProperty("oracle.jdbc.defaultRowPrefetch", "100");
			Lists lists = PlsqlPackages.create(Lists.class, prefetching);

			assertThatThrownBy(() -> lists.manyOrders(1200))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessage("manyOrders(int): a cursor of Order has a column that is a nested cursor, [ITEMS],"
							+ " CURSOR(...): the database opens one for each row it sends, and this cursor fetches 100"
							+ " rows at a time, so about 100 open at once, past the session's OPEN_CURSORS, the"
							+ " database's limit, ORA-01000, after 0 rows. Fetch fewer rows at a time, as with a lower"
							+ " oracle.jdbc.defaultRowPrefetch, or return the child rows from a cursor of their own,"
							+ " with their parent's key, or aggregate them, as with JSON_ARRAYAGG, and read the text"
							+ " as a String or a PlsqlJson");
		}
	}

	@Test
	@DisplayName("one session, read again and again: no cursor is left behind")
	void again() throws SQLException {
		try (Connection connection = pool.getConnection()) {
			Orders orders = PlsqlPackages.using(PlsqlPackages.create(Orders.class, pool), connection);
			for (int i = 0; i < 5; i++) {
				assertThat(orders.manyOrders(1200)).hasSize(1200);
			}
		}
	}
}
