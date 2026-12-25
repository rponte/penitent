package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code JSON}'s own family, {@code OracleJson} (#594). A value is sent as its JSON text, refused as before where JSON
 * has no form for it. The text is bound with the JSON type, which drivers 21 and later parse into OSON while binding
 * (#140). The text was already checked, so what the driver still refuses there is a limit of its own, which becomes a
 * {@code PlsqlMappingException} with its message; any other failure goes as it is. The failures are the ones measured
 * with drivers 21 and 23, played by a statement that throws them.
 */
class OracleJsonTest {

	private static final OracleType JSON = OracleType.of(OracleScalar.of("JSON"));

	private static final Where.Parameter DOC = new Where.Parameter("P_DOC", "SHOP.PKG.P");

	/** A statement whose setObject throws the failure, or records what was bound when there is none. */
	private static CallableStatement throwing(Throwable failure, List<Object> bound) {
		return (CallableStatement) Proxy.newProxyInstance(OracleJsonTest.class.getClassLoader(),
				new Class<?>[] { CallableStatement.class }, (proxy, method, args) -> {
					if (method.getName().equals("setObject")) {
						if (failure != null) {
							throw failure;
						}
						bound.add(args[1]);
						bound.add(args[2]);
						return null;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	@DisplayName("JSON is a family of its own, which refuses no Java type as such: the codec refuses a value JSON has no"
			+ " form for")
	void a_family_of_its_own() {
		assertThat(JSON).isInstanceOf(OracleJson.class);
		for (Direction direction : Direction.values()) {
			assertThat(JSON.refusal(java.time.LocalTime.class, direction)).isNull();
		}
		assertThat(JSON.timeZoneRefusal(java.time.Instant.class)).isNull();
	}

	@Test
	@DisplayName("a value is sent as its JSON text: a Map written, a text checked and kept, a null as it is")
	void sent_as_text() {
		assertThat(((Family) JSON).sent(java.util.Map.of("a", 1), DOC)).isEqualTo("{\"a\":1}");
		assertThat(((Family) JSON).sent("[1, 2]", DOC)).isEqualTo("[1, 2]");
		assertThat(((Family) JSON).sent(null, DOC)).isNull();
	}

	@Test
	@DisplayName("a text that is not JSON, or a value JSON has no form for, is refused naming the parameter and its"
			+ " routine, with the codec's refusal as the cause")
	void refused_as_sent() {
		assertThatThrownBy(() -> ((Family) JSON).sent("{", DOC)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("P_DOC of SHOP.PKG.P: ").hasCauseInstanceOf(ScalarCodec.ConversionException.class);
		assertThatThrownBy(() -> ((Family) JSON).sent(java.time.LocalTime.NOON, DOC)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("P_DOC of SHOP.PKG.P: ");
	}

	@Test
	@DisplayName("the text goes with the JSON type, OracleTypes.JSON, 2016")
	void binds_the_json_type() throws SQLException {
		List<Object> bound = new ArrayList<>();
		JSON.bind(throwing(null, bound), 1, "{\"a\":1}", false, DOC, null);
		assertThat(bound).containsExactly("{\"a\":1}", 2016);
	}

	@Test
	@DisplayName("driver 23's JSON codes, ORA-26300 to ORA-26399, such as ORA-26338 for a key above 65,535 bytes, become"
			+ " a mapping failure with the driver's message")
	void driver_23_json_codes() {
		SQLException keyTooLong = new SQLException("ORA-26338: The keys of a JSON object may not exceed 65,535 bytes",
				"99999", 26338);
		assertThatThrownBy(() -> JSON.bind(throwing(keyTooLong, null), 1, "{}", false, DOC, null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("P_DOC is Oracle's JSON type, and the driver refused the text while binding it, at a limit of"
						+ " its own: SQLException: ORA-26338: The keys of a JSON object may not exceed 65,535 bytes")
				.hasCause(keyTooLong);
	}

	@Test
	@DisplayName("driver 21's internal error, ORA-17001, which it gives for every JSON failure, such as a key above 256"
			+ " bytes, becomes a mapping failure")
	void driver_21_internal_error() {
		SQLException keyTooLong = new SQLException("the UTF-8 encoded key length must not be greater than 256 bytes",
				"99999", 17001);
		assertThatThrownBy(() -> JSON.bind(throwing(keyTooLong, null), 1, "{}", false, DOC, null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("at a limit of its own: SQLException: the UTF-8 encoded key length must not be"
						+ " greater than 256 bytes");
	}

	@Test
	@DisplayName("a runtime exception of the driver, such as driver 21's bare ArrayIndexOutOfBoundsException at 10,000"
			+ " levels of nesting, or an IllegalArgumentException, becomes a mapping failure instead of escaping")
	void runtime_exceptions() {
		ArrayIndexOutOfBoundsException deep = new ArrayIndexOutOfBoundsException("Index -128 out of bounds for length 256");
		assertThatThrownBy(() -> JSON.bind(throwing(deep, null), 1, "[]", false, DOC, null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("at a limit of its own: ArrayIndexOutOfBoundsException: Index -128 out of bounds"
						+ " for length 256")
				.hasCause(deep);
		assertThatThrownBy(() -> JSON.bind(throwing(new IllegalArgumentException(), null), 1, "{}", false, DOC, null))
				.isInstanceOf(PlsqlMappingException.class);
	}

	@Test
	@DisplayName("any other failure while binding is not the driver's JSON, and goes as it is: a closed statement, say")
	void other_failures_go_as_they_are() {
		SQLException closed = new SQLException("Closed Statement", "99999", 17009);
		assertThatThrownBy(() -> JSON.bind(throwing(closed, null), 1, "{}", false, DOC, null)).isSameAs(closed);
		assertThatCode(() -> JSON.bind(throwing(null, new ArrayList<>()), 1, "{}", false, DOC, null))
				.doesNotThrowAnyException();
	}
}
