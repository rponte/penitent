package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.dialect.Session;
import oracle.jdbc.OracleConnection;

/**
 * A stub's scalar, as its type writes it for {@code penitent-test} (#606): a call's checks of a value bound, in their
 * order and with their messages, PL/SQL's 32,767 included (#605), without the temporary LOB a call binds a text or bytes
 * through, since the stub writes the value as PL/SQL and never sends it.
 */
class WritableFamiliesTest {

	/** A connection whose database is in AL32UTF8, 873, as a session reads it without a round trip. */
	private static final Connection CONNECTION = connection(873);

	private static final Session SESSION = Session.of(CONNECTION);

	private static Object writable(String type, Object value, BooleanStrategy flag, Where where, String named) {
		return OracleType.of(OracleScalar.of(type)).writable(value, flag, where, named, SESSION, CONNECTION);
	}

	private static final BooleanStrategy TEXT = BooleanStrategy.text(null);

	private static final Where WHERE = new Where.Parameter("P_VALUE", "PKG.F");

	@Test
	@DisplayName("NaN and the infinities are refused for a type that does not hold them, naming what the stub gives")
	void not_finite() {
		assertThatThrownBy(() -> writable("NUMBER", Double.NaN, TEXT, WHERE, "the value it returns"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("the value it returns");
		assertThatThrownBy(() -> writable("VARCHAR2", Float.POSITIVE_INFINITY, TEXT, WHERE, "P_VALUE"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("P_VALUE");
		assertThat(writable("BINARY_DOUBLE", Double.NaN, TEXT, WHERE, "P_VALUE")).isEqualTo(Double.NaN);
	}

	@Test
	@DisplayName("a number beyond NUMBER's range is refused as the parameter is NUMBER; a BINARY_DOUBLE holds it")
	void beyond_number() {
		assertThatThrownBy(() -> writable("NUMBER", new BigDecimal("1e130"), TEXT, WHERE, "P_VALUE"))
				.isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("P_VALUE is NUMBER: ");
		assertThat(writable("BINARY_DOUBLE", 1e130, TEXT, WHERE, "P_VALUE")).isEqualTo(1e130);
	}

	@Test
	@DisplayName("a Boolean is its strategy's literal")
	void boolean_literal() {
		assertThat(writable("VARCHAR2", true, BooleanStrategy.text(null), WHERE, "P_FLAG")).isEqualTo("Y");
	}

	@Test
	@DisplayName("a text for a CLOB stays a text, with no temporary LOB; a text beyond PL/SQL's 32,767 bytes is refused as"
			+ " a call refuses it (#605), naming a return value's LOB as the function's")
	void no_lob_and_the_plsql_limit() {
		assertThat(writable("CLOB", "x", TEXT, WHERE, "P_TEXT")).isEqualTo("x");
		String atLimit = "x".repeat(32_767);
		assertThat(writable("VARCHAR2", atLimit, TEXT, WHERE, "P_TEXT")).isEqualTo(atLimit);
		String beyond = "x".repeat(32_768);
		assertThatThrownBy(() -> writable("VARCHAR2", beyond, TEXT, WHERE, "P_TEXT"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("P_VALUE of PKG.F is a VARCHAR2, which PL/SQL holds up to 32,767 bytes in the database's"
						+ " character set, and the value is 32,768: declare the parameter a CLOB");
		assertThatThrownBy(() -> writable("VARCHAR2", beyond, TEXT, new Where.ReturnValue("PKG.F"), "the value it returns"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("and the value is 32,768: declare the function to return a CLOB");
		assertThatThrownBy(() -> writable("RAW", new byte[32_768], TEXT, WHERE, "P_VALUE"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("and the value is 32,768: declare the parameter a BLOB");
	}

	private static Connection connection(int charset) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(
				WritableFamiliesTest.class.getClassLoader(), new Class<?>[] { DatabaseMetaData.class },
				(proxy, method, args) -> switch (method.getName()) {
				case "getDatabaseMajorVersion", "getDriverMajorVersion" -> 23;
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> throw new UnsupportedOperationException(method.getName());
				});
		return (Connection) Proxy.newProxyInstance(WritableFamiliesTest.class.getClassLoader(),
				new Class<?>[] { OracleConnection.class }, (proxy, method, args) -> switch (method.getName()) {
				case "getStructAttrCsId" -> (short) charset;
				case "getMetaData" -> metadata;
				case "unwrap" -> proxy;
				case "isWrapperFor" -> true;
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				case "toString" -> "fake connection in charset " + charset;
				default -> throw new UnsupportedOperationException(method.getName() + Arrays.toString(args));
				});
	}
}
