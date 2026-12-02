package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * A call's SQL, as sent to the driver on one line, and as the call log shows it, {@code prettySql()}: one argument per
 * line from three on, and a block one statement per line. Both come from the same parts, so the log shows what was
 * sent: without their blanks, the two are the same text. Without a database.
 */
class CallStatementTest {

	private static final Carriers DRIVER_23 = Carriers.of(new DriverProfile(23, 23));
	private static final Carriers DRIVER_19 = Carriers.of(new DriverProfile(19, 23));
	private static final Carriers DRIVER_23_ON_21C = Carriers.of(new DriverProfile(23, 21));

	private static Argument returns(String type) {
		return new Argument(0, null, type, "OUT", null, null, null, false, null);
	}

	private static Argument parameter(int position, String name, String type, String inOut) {
		return new Argument(position, name, type, inOut, null, null, null, false, null);
	}

	private static CallStatement statement(RoutineMetadata routine, int arguments, boolean function, Carriers carriers) {
		CallStatement statement = routine.callPlan(arguments, function, carriers).statement();
		// whatever the layout, the log shows the SQL that was sent
		assertThat(statement.prettySql().replaceAll("\\s", "")).isEqualTo(statement.sql().replaceAll("\\s", ""));
		return statement;
	}

	@Test
	@DisplayName("a call of fewer than three arguments: on one line, as sent")
	void few_arguments() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "F", List.of(returns("NUMBER"),
				parameter(1, "P_ID", "NUMBER", "IN"), parameter(2, "P_NOTE", "VARCHAR2", "IN")), false);

		CallStatement statement = statement(routine, 2, true, DRIVER_23);

		assertThat(statement.prettySql()).isEqualTo("{? = call SHOP.ORDERS_PKG.F(P_ID => ?, P_NOTE => ?)}");
	}

	@Test
	@DisplayName("from three arguments on: one per line, the names aligned, as the log showed them")
	void one_per_line() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "F", List.of(returns("NUMBER"),
				parameter(1, "P_A", "NUMBER", "IN"), parameter(2, "P_TOTAL", "NUMBER", "OUT"),
				parameter(3, "P_C", "NUMBER", "IN/OUT")), false);

		CallStatement statement = statement(routine, 3, true, DRIVER_23);

		assertThat(statement.prettySql()).isEqualTo("""
				{? = call SHOP.ORDERS_PKG.F(
				  P_A     => ?,
				  P_TOTAL => ?,
				  P_C     => ?
				)}""");
	}

	@Test
	@DisplayName("a procedure from three arguments on")
	void procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", null, "P", List.of(parameter(1, "A", "NUMBER", "IN"),
				parameter(2, "B", "NUMBER", "IN"), parameter(3, "C", "NUMBER", "IN")), false);

		assertThat(statement(routine, 3, false, DRIVER_23).prettySql()).isEqualTo("""
				{call SHOP.P(
				  A => ?,
				  B => ?,
				  C => ?
				)}""");
	}

	@Test
	@DisplayName("a JSON with driver 19: its placeholders and the return value's conversion, as sent")
	void json_carrier() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "MERGE", List.of(returns("JSON"),
				parameter(1, "P_A", "JSON", "IN"), parameter(2, "P_B", "JSON", "IN"), parameter(3, "P_N", "NUMBER", "IN")),
				false);

		assertThat(statement(routine, 3, true, DRIVER_19).prettySql()).isEqualTo("""
				{? = call JSON_SERIALIZE(SHOP.DOCS_PKG.MERGE(
				  P_A => JSON(?),
				  P_B => JSON(?),
				  P_N => ?
				) RETURNING CLOB)}""");
	}

	@Test
	@DisplayName("a block, for a BOOLEAN that comes back with driver 23 before 23ai: one statement per line")
	void block() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "MULTI", List.of(returns("PL/SQL BOOLEAN"),
				parameter(1, "W", "VARCHAR2", "IN"), parameter(2, "O1", "PL/SQL BOOLEAN", "OUT"),
				parameter(3, "O2", "PL/SQL BOOLEAN", "IN/OUT"), parameter(4, "T", "VARCHAR2", "OUT")), false);

		assertThat(statement(routine, 4, true, DRIVER_23_ON_21C).prettySql()).isEqualTo("""
				DECLARE
				  penitent_2 BOOLEAN;
				  penitent_3 BOOLEAN;
				  penitent_r BOOLEAN;
				BEGIN
				  penitent_3 := CASE ? WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;
				  penitent_r := SHOP.FLAGS_PKG.MULTI(
				    W  => ?,
				    O1 => penitent_2,
				    O2 => penitent_3,
				    T  => ?
				  );
				  ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;
				  ? := CASE WHEN penitent_2 THEN 1 WHEN NOT penitent_2 THEN 0 END;
				  ? := CASE WHEN penitent_3 THEN 1 WHEN NOT penitent_3 THEN 0 END;
				END;""");
	}

	@Test
	@DisplayName("a block with fewer than three arguments: the call on its line")
	void block_few_arguments() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "INVERT", List.of(
				parameter(1, "P_VALUE", "PL/SQL BOOLEAN", "IN/OUT")), false);

		assertThat(statement(routine, 1, false, DRIVER_23_ON_21C).prettySql()).isEqualTo("""
				DECLARE
				  penitent_1 BOOLEAN;
				BEGIN
				  penitent_1 := CASE ? WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;
				  SHOP.FLAGS_PKG.INVERT(P_VALUE => penitent_1);
				  ? := CASE WHEN penitent_1 THEN 1 WHEN NOT penitent_1 THEN 0 END;
				END;""");
	}
}
