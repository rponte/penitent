package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.SQLException;
import java.util.Map;

import javax.sql.rowset.serial.SerialClob;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The read of an {@code OUT}'s or a return value's value by its type (#596): what each family asks of the statement,
 * which the path tested by the type's name before. A statement plays what the driver gives.
 */
class ReadFamiliesTest {

	private static OracleType type(String name) {
		return OracleType.of(OracleScalar.of(name));
	}

	/** A statement whose getObject gives {@code object}, getString {@code text}, and wasNull {@code wasNull}. */
	private static CallableStatement giving(Object object, String text, boolean wasNull) {
		return (CallableStatement) Proxy.newProxyInstance(ReadFamiliesTest.class.getClassLoader(),
				new Class<?>[] { CallableStatement.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getObject" -> object;
					case "getString" -> text;
					case "wasNull" -> wasNull;
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	@DisplayName("JSON is read from its text, as the declared type takes it, not by getObject")
	void json_from_its_text() throws SQLException {
		assertThat(type("JSON").read(giving(null, "{\"a\":1}", false), 1, Map.class, true))
				.isEqualTo(Map.of("a", BigDecimal.ONE));
	}

	@Test
	@DisplayName("an OUT CHAR or NCHAR has the blanks PL/SQL padded it with taken off, a return value keeps them")
	void fixed_length_out_without_padding() throws SQLException {
		assertThat(type("CHAR").read(giving("ab   ", null, false), 1, String.class, true)).isEqualTo("ab");
		assertThat(type("NCHAR").read(giving("ab   ", null, false), 1, String.class, true)).isEqualTo("ab");
		assertThat(type("CHAR").read(giving("ab   ", null, false), 1, String.class, false)).isEqualTo("ab   ");
		assertThat(type("VARCHAR2").read(giving("ab   ", null, false), 1, String.class, true)).isEqualTo("ab   ");
	}

	@Test
	@DisplayName("an OUT CHAR registered as a CLOB, from 32,767 bytes, is read whole, without its blanks")
	void fixed_length_out_from_a_clob() throws SQLException {
		assertThat(type("CHAR").read(giving(new SerialClob("ab  ".toCharArray()), null, false), 1, String.class, true))
				.isEqualTo("ab");
	}

	@Test
	@DisplayName("a BOOLEAN's NULL, which driver 21 gives as false, is told by wasNull")
	void boolean_null_by_was_null() throws SQLException {
		assertThat(type("PL/SQL BOOLEAN").read(giving(false, null, true), 1, Boolean.class, true)).isNull();
		assertThat(type("PL/SQL BOOLEAN").read(giving(false, null, false), 1, Boolean.class, true)).isEqualTo(false);
	}

	@Test
	@DisplayName("another type is read by getObject, as the driver gives it")
	void others_by_get_object() throws SQLException {
		assertThat(type("NUMBER").read(giving(BigDecimal.TEN, null, false), 1, BigDecimal.class, true))
				.isEqualTo(BigDecimal.TEN);
	}

	@Test
	@DisplayName("the value, as Java receives it, is the codec's decode, by the Java type")
	void received_by_the_java_type() {
		assertThat(type("NUMBER").received(BigDecimal.TEN, Integer.class, null, null)).isEqualTo(10);
		assertThat(type("VARCHAR2").received(null, String.class, null, null)).isNull();
	}
}
