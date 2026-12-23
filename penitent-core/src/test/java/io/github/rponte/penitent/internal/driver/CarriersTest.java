package io.github.rponte.penitent.internal.driver;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * The carrier of a {@code BOOLEAN} that comes back, with driver 23 against a database before 23ai (#138): the call's
 * block hands it back as a number, which reads a {@code NULL} right, where the driver reads it as {@code true} or
 * {@code false}. On its own, over fake connections and a recording statement (#552); {@code NullBooleanOutputTest}
 * runs it against the database.
 */
class CarriersTest {

	private static final Argument OUT = new Argument(1, "P_FLAG", "PL/SQL BOOLEAN", "OUT", null, null, null, false);
	private static final Argument IN_OUT = new Argument(1, "P_FLAG", "PL/SQL BOOLEAN", "IN/OUT", null, null, null,
			false);
	private static final Argument IN = new Argument(1, "P_FLAG", "PL/SQL BOOLEAN", "IN", null, null, null, false);

	@Test
	@DisplayName("driver 23 before 23ai: an OUT or an IN OUT BOOLEAN through a local BOOLEAN, handed back as 1, 0 or NULL")
	void boolean_as_number() throws Exception {
		Carriers carriers = Carriers.of(DriverProfile.of(connection(23, 12, 2)));

		Carrier carrier = carriers.of(OUT).orElseThrow();
		assertThat(carriers.of(IN_OUT)).containsSame(carrier);
		BlockCarrier block = (BlockCarrier) carrier;
		assertThat(block.variableType()).isEqualTo("BOOLEAN");
		assertThat(block.input("l_flag")).isEqualTo("l_flag := (? = 1);");
		assertThat(block.output("l_flag")).isEqualTo("? := CASE WHEN l_flag THEN 1 WHEN NOT l_flag THEN 0 END;");

		List<String> calls = new ArrayList<>();
		CallableStatement statement = recording(calls);
		carrier.bind(statement, 2, true);
		carrier.bind(statement, 3, false);
		carrier.bindNull(statement, 4);
		carrier.registerOut(statement, 5);
		assertThat(calls).containsExactly(
				"setObject 2 " + BigDecimal.ONE + " " + Types.NUMERIC,
				"setObject 3 " + BigDecimal.ZERO + " " + Types.NUMERIC,
				"setNull 4 " + Types.NUMERIC,
				"registerOutParameter 5 " + Types.NUMERIC);
	}

	@Test
	@DisplayName("no carrier for a BOOLEAN that only goes in, with driver 23 on 23ai, nor with driver 19 before it")
	void no_carrier_elsewhere() {
		assertThat(Carriers.of(DriverProfile.of(connection(23, 12, 2))).of(IN)).isEmpty();
		assertThat(Carriers.of(DriverProfile.of(connection(23, 23, 26))).of(OUT)).isEmpty();
		assertThat(Carriers.of(DriverProfile.of(connection(19, 12, 2))).of(OUT)).isEmpty();
	}

	/** A connection of driver {@code driver} and database {@code databaseMajor}.{@code databaseMinor}. */
	private static Connection connection(int driver, int databaseMajor, int databaseMinor) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(CarriersTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getDriverMajorVersion" -> driver;
					case "getDriverVersion" -> driver == 23 ? "23.26.4.0.0" : "19.33.0.0.0";
					case "getDatabaseMajorVersion" -> databaseMajor;
					case "getDatabaseMinorVersion" -> databaseMinor;
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (Connection) Proxy.newProxyInstance(CarriersTest.class.getClassLoader(),
				new Class<?>[] { Connection.class }, (proxy, method, args) -> {
					if (method.getName().equals("getMetaData")) {
						return metadata;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	/** A statement that records each bind and registration, its arguments joined by blanks. */
	private static CallableStatement recording(List<String> calls) {
		return (CallableStatement) Proxy.newProxyInstance(CarriersTest.class.getClassLoader(),
				new Class<?>[] { CallableStatement.class }, (proxy, method, args) -> {
					StringBuilder call = new StringBuilder(method.getName());
					for (Object arg : args) {
						call.append(' ').append(arg);
					}
					calls.add(call.toString());
					return null;
				});
	}
}
