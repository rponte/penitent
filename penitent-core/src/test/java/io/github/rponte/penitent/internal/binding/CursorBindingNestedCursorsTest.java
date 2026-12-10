package io.github.rponte.penitent.internal.binding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;

/**
 * How a cursor with nested cursor columns no property reads is read (#401), on a cursor made of JDK proxies: what is
 * asked of the driver, which a database does not show, and the refusal of an {@code ORA-01000} that a database gives
 * only past a limit that varies.
 */
class CursorBindingNestedCursorsTest {

	public record OrderId(BigDecimal id) {
	}

	/** What the cursor was asked: each call, as {@code method} or {@code method:argument}. */
	private final List<String> calls = new ArrayList<>();

	/**
	 * A cursor of {@code rows} rows, its columns {@code ID} and, for each of {@code cursorColumns}, a nested cursor;
	 * its {@code next()} fails with {@code failure} once {@code failAt} rows are read, if given.
	 */
	private ResultSet cursor(int rows, List<String> cursorColumns, SQLException failure, int failAt) {
		List<String> labels = new ArrayList<>(List.of("ID"));
		labels.addAll(cursorColumns);
		ResultSetMetaData metadata = proxy(ResultSetMetaData.class, (method, args) -> switch (method) {
			case "getColumnCount" -> labels.size();
			case "getColumnLabel", "getColumnName" -> labels.get((int) args[0] - 1);
			case "getColumnType" -> (int) args[0] == 1 ? java.sql.Types.NUMERIC : -10;
			case "getColumnTypeName" -> (int) args[0] == 1 ? "NUMBER" : "REFCURSOR";
			case "getPrecision", "getScale" -> 0;
			default -> null;
		});
		Statement statement = proxy(Statement.class, (method, args) -> {
			calls.add("statement." + method + (args == null ? "" : ":" + args[0]));
			return null;
		});
		int[] row = { 0 };
		return proxy(ResultSet.class, (method, args) -> switch (method) {
			case "getMetaData" -> metadata;
			case "getStatement" -> statement;
			case "getFetchSize" -> 10;
			case "next" -> {
				if (failure != null && row[0] == failAt) {
					throw failure;
				}
				yield ++row[0] <= rows;
			}
			case "getBigDecimal" -> BigDecimal.valueOf(row[0]);
			case "getObject" -> {
				int column = (int) args[0];
				if (column == 1) {
					yield BigDecimal.valueOf(row[0]);
				}
				int at = row[0];
				ResultSetMetaData childMetadata = proxy(ResultSetMetaData.class, (method2, args2) -> switch (method2) {
					case "getColumnCount" -> 1;
					case "getColumnLabel", "getColumnName" -> "N";
					case "getColumnType" -> java.sql.Types.NUMERIC;
					case "getColumnTypeName" -> "NUMBER";
					default -> 0;
				});
				int[] childRow = { 0 };
				yield proxy(ResultSet.class, (child, childArgs) -> switch (child) {
					case "close" -> {
						calls.add("close:" + labels.get(column - 1) + "@" + at);
						yield null;
					}
					case "getMetaData" -> childMetadata;
					case "next" -> {
						calls.add("next:" + labels.get(column - 1) + "@" + at);
						yield ++childRow[0] <= 1;
					}
					case "getBigDecimal", "getObject" -> BigDecimal.valueOf(at * 10L);
					case "getFetchSize" -> 10;
					case "wasNull" -> false;
					default -> null;
				});
			}
			case "wasNull" -> false;
			default -> null;
		});
	}

	@FunctionalInterface
	private interface Answer {
		Object answer(String method, Object[] args) throws Throwable;
	}

	private static <T> T proxy(Class<T> type, Answer answer) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
				(self, method, args) -> answer.answer(method.getName(), args)));
	}

	public record Item(BigDecimal n) {
	}

	public record OrderWithItems(BigDecimal id, List<Item> items) {
	}

	private List<Object> read(ResultSet rs) throws SQLException {
		return read(OrderId.class, rs);
	}

	private List<Object> read(Class<?> type, ResultSet rs) throws SQLException {
		return CursorBinding.of(type, PlsqlConverters.of(), null).readAll(rs, null, ValueConversion.DEFAULT, null);
	}

	@Test
	@DisplayName("a nested cursor read into a List (#121): bounded as one no property reads, each child read while its"
			+ " row is current and closed once read, the one no property reads closed too")
	void read_and_closed() throws SQLException {
		List<Object> rows = read(OrderWithItems.class, cursor(2, List.of("ITEMS", "MORE"), null, 0));

		assertThat(rows).containsExactly(new OrderWithItems(BigDecimal.ONE, List.of(new Item(BigDecimal.TEN))),
				new OrderWithItems(BigDecimal.valueOf(2), List.of(new Item(BigDecimal.valueOf(20)))));
		assertThat(calls).containsExactly("statement.setFetchSize:10", "next:ITEMS@1", "next:ITEMS@1",
				"close:ITEMS@1", "close:MORE@1", "next:ITEMS@2", "next:ITEMS@2", "close:ITEMS@2", "close:MORE@2");
	}

	@Test
	@DisplayName("ORA-01000 with a nested cursor read into a List: the fetch size, and the ways out but leaving it out")
	void out_of_cursors_read() {
		SQLException failure = new SQLException("ORA-01000: maximum open cursors exceeded", "60000", 1000);

		Throwable thrown = catchThrowable(() -> read(OrderWithItems.class, cursor(100, List.of("ITEMS"), failure,
				0)));

		assertThat(thrown).isInstanceOf(PlsqlMappingException.class).hasCause(failure)
				.hasMessage("a cursor of OrderWithItems has a column that is a nested cursor, [ITEMS], CURSOR(...):"
						+ " the database opens one for each row it sends, and this cursor fetches 10 rows at a time,"
						+ " so about 10 open at once, past the session's OPEN_CURSORS, the database's limit,"
						+ " ORA-01000, after 0 rows. Fetch fewer rows at a time, as with a lower"
						+ " oracle.jdbc.defaultRowPrefetch, or return the child rows from a cursor of their own, with"
						+ " their parent's key, or aggregate them, as with JSON_ARRAYAGG, and read the text as a"
						+ " String or a PlsqlJson");
	}

	@Test
	@DisplayName("the fetch size set on the cursor's statement, before its first row, and each row's children closed")
	void bounded_and_closed() throws SQLException {
		List<Object> rows = read(cursor(2, List.of("ITEMS", "MORE"), null, 0));

		assertThat(rows).containsExactly(new OrderId(BigDecimal.ONE), new OrderId(BigDecimal.valueOf(2)));
		assertThat(calls).containsExactly("statement.setFetchSize:10", "close:ITEMS@1", "close:MORE@1",
				"close:ITEMS@2", "close:MORE@2");
	}

	@Test
	@DisplayName("a cursor without nested cursors: its fetch size left to the driver, nothing closed")
	void none() throws SQLException {
		assertThat(read(cursor(2, List.of(), null, 0))).hasSize(2);
		assertThat(calls).isEmpty();
	}

	@Test
	@DisplayName("ORA-01000 while reading, alone or under ORA-00604: refused naming the columns, the fetch size, how"
			+ " many open at once, the way out")
	void out_of_cursors() {
		SQLException alone = new SQLException("ORA-01000: maximum open cursors exceeded", "60000", 1000);
		SQLException recursive = new SQLException("ORA-00604: error occurred at recursive SQL level 1\n"
				+ "ORA-01000: maximum open cursors for session exceeded", "60000", 604);
		for (SQLException failure : List.of(alone, recursive)) {
			Throwable thrown = catchThrowable(() -> read(cursor(100, List.of("ITEMS", "MORE"), failure, 30)));

			assertThat(thrown).isInstanceOf(PlsqlMappingException.class).hasCause(failure)
					.hasMessage("a cursor of OrderId has columns that are nested cursors, [ITEMS, MORE], CURSOR(...),"
							+ " which no property reads: the database opens one of each for each row it sends, and"
							+ " this cursor fetches 10 rows at a time, so about 20 open at once, past the session's"
							+ " OPEN_CURSORS, the database's limit, ORA-01000, after 30 rows. Leave the columns out of"
							+ " the cursor, aggregate their rows, as with JSON_ARRAYAGG, and read the text as a String"
							+ " or a PlsqlJson, or fetch fewer rows at a time, as with a lower"
							+ " oracle.jdbc.defaultRowPrefetch");
		}
	}

	@Test
	@DisplayName("ORA-01000 with one nested cursor column: one for each row, as many open as the fetch size")
	void out_of_cursors_one_column() {
		SQLException failure = new SQLException("ORA-01000: maximum open cursors exceeded", "60000", 1000);

		Throwable thrown = catchThrowable(() -> read(cursor(100, List.of("ITEMS"), failure, 0)));

		assertThat(thrown).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("a cursor of OrderId has a column that is a nested cursor, [ITEMS], CURSOR(...), which no"
						+ " property reads: the database opens one for each row it sends, and this cursor fetches 10"
						+ " rows at a time, so about 10 open at once, past the session's OPEN_CURSORS, the database's"
						+ " limit, ORA-01000, after 0 rows. Leave the column out of the cursor, aggregate its rows, as"
						+ " with JSON_ARRAYAGG, and read the text as a String or a PlsqlJson, or fetch fewer rows at a"
						+ " time, as with a lower oracle.jdbc.defaultRowPrefetch");
	}

	@Test
	@DisplayName("ORA-01000 where no nested cursor is left unread, and any other failure: as the driver gave it")
	void other_failures() {
		SQLException outOfCursors = new SQLException("ORA-01000: maximum open cursors exceeded", "60000", 1000);
		SQLException other = new SQLException("ORA-01476: divisor is equal to zero", "22012", 1476);

		assertThat(catchThrowable(() -> read(cursor(5, List.of(), outOfCursors, 1)))).isSameAs(outOfCursors);
		assertThat(catchThrowable(() -> read(cursor(5, List.of("ITEMS"), other, 1)))).isSameAs(other);
	}
}
