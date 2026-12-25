package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The read of a cursor's column by its type (#598): what each family asks of the row, with the column's code the plan
 * keeps, which the read asked the metadata for on each row before. A result set plays what the driver gives.
 */
class ColumnReadFamiliesTest {

	private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 25, 12, 0);

	private static OracleType type(String name) {
		return OracleType.of(OracleScalar.of(name));
	}

	/** A row whose getObject gives {@code object}, getString {@code text}, and records what it was asked for. */
	private static ResultSet giving(Object object, String text, List<Object> asked) {
		return (ResultSet) Proxy.newProxyInstance(ColumnReadFamiliesTest.class.getClassLoader(),
				new Class<?>[] { ResultSet.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getObject" -> {
						asked.add(args.length == 2 ? args[1] : "getObject");
						yield args.length == 2 && args[1] == LocalDate.class ? NOON.toLocalDate()
								: args.length == 2 ? NOON : object;
					}
					case "getString" -> {
						asked.add("getString");
						yield text;
					}
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	@DisplayName("a JSON column, of the driver's code 2016, is read from its text; a column the driver does not give"
			+ " that code is read by getObject, whatever its name")
	void json_by_its_code() throws SQLException {
		List<Object> asked = new ArrayList<>();
		assertThat(type("JSON").read(giving(null, "{\"a\":1}", asked), 1, Map.class, SqlTypes.JSON))
				.isEqualTo(Map.of("a", BigDecimal.ONE));
		assertThat(type("JSON").read(giving("{}", null, asked), 1, String.class, Types.VARCHAR)).isEqualTo("{}");
		assertThat(asked).containsExactly("getString", "getObject");
	}

	@Test
	@DisplayName("a DATE or a TIMESTAMP column is asked for the local type declared, or a LocalDateTime for a String or a"
			+ " java.sql.Date, not through the JVM's zone")
	void dates_as_local() throws SQLException {
		List<Object> asked = new ArrayList<>();
		assertThat(type("DATE").read(giving(null, null, asked), 1, LocalDate.class, Types.TIMESTAMP))
				.isEqualTo(NOON.toLocalDate());
		assertThat(type("DATE").read(giving(null, null, asked), 1, String.class, Types.DATE)).isEqualTo(NOON);
		assertThat(type("TIMESTAMP").read(giving(null, null, asked), 1, java.sql.Date.class, Types.TIMESTAMP))
				.isEqualTo(NOON);
		assertThat(asked).containsExactly(LocalDate.class, LocalDateTime.class, LocalDateTime.class);
	}

	@Test
	@DisplayName("a DATE read into another type, as a Timestamp, goes by getObject")
	void dates_otherwise_by_get_object() throws SQLException {
		List<Object> asked = new ArrayList<>();
		java.sql.Timestamp stamp = java.sql.Timestamp.valueOf(NOON);
		assertThat(type("DATE").read(giving(stamp, null, asked), 1, java.sql.Timestamp.class, Types.TIMESTAMP))
				.isEqualTo(stamp);
		assertThat(asked).containsExactly("getObject");
	}

	@Test
	@DisplayName("another type is read by getObject, as the driver gives it")
	void others_by_get_object() throws SQLException {
		List<Object> asked = new ArrayList<>();
		assertThat(type("NUMBER").read(giving(BigDecimal.TEN, null, asked), 1, Long.class, Types.NUMERIC))
				.isEqualTo(BigDecimal.TEN);
		assertThat(type("VARCHAR2").read(giving("x", null, asked), 1, String.class, Types.VARCHAR)).isEqualTo("x");
		assertThat(asked).containsExactly("getObject", "getObject");
	}
}
