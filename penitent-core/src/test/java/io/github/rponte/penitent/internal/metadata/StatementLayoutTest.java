package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.StatementLayout.Positions;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * The plan of a direct call (#230): its SQL, and where each value is bound and read, the same as the positions every
 * call had before the plan, one per argument after the return value's, so that the refactor changes nothing. Without a
 * database: the routine is described by hand.
 */
class StatementLayoutTest {

	private static final Carriers DRIVER_23 = Carriers.of(new DriverProfile(23, 23));
	private static final Carriers DRIVER_19 = Carriers.of(new DriverProfile(19, 23));

	private static Argument returns(String type) {
		return new Argument(0, null, type, "OUT", null, null, null, false, null);
	}

	private static Argument parameter(int position, String name, String type, String inOut, boolean defaulted) {
		return new Argument(position, name, type, inOut, null, null, null, defaulted, null);
	}

	@Test
	@DisplayName("a function: the return value at 1, then an IN, an OUT and an IN OUT, each at its position")
	void function() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "PLACE", List.of(returns("NUMBER"),
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_TOTAL", "NUMBER", "OUT", false),
				parameter(3, "P_NOTE", "VARCHAR2", "IN/OUT", false)), false);

		StatementLayout plan = routine.statementLayout(3, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.PLACE(P_ID => ?, P_TOTAL => ?, P_NOTE => ?)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.arguments()).containsExactly(new Positions(2, Positions.NONE), new Positions(Positions.NONE, 3), new Positions(4, 4));
	}

	@Test
	@DisplayName("a procedure: no return value, the first argument at 1")
	void procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "CANCEL", List.of(
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_DONE", "VARCHAR2", "OUT", false)), false);

		StatementLayout plan = routine.statementLayout(2, false, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{call SHOP.ORDERS_PKG.CANCEL(P_ID => ?, P_DONE => ?)}");
		assertThat(plan.result()).isEqualTo(Positions.NONE);
		assertThat(plan.arguments()).containsExactly(new Positions(1, Positions.NONE), new Positions(Positions.NONE, 2));
	}

	@Test
	@DisplayName("parameters left out, as their DEFAULT: only those the method gives are in the call and the plan")
	void defaults_left_out() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", null, "TOTAL_OF", List.of(returns("NUMBER"),
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_TAX", "NUMBER", "IN", true)), false);

		StatementLayout plan = routine.statementLayout(1, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.TOTAL_OF(P_ID => ?)}");
		assertThat(plan.arguments()).containsExactly(new Positions(2, Positions.NONE));
	}

	@Test
	@DisplayName("no argument at all: no parentheses")
	void no_arguments() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "NEXT_ID", List.of(returns("NUMBER")),
				false);

		StatementLayout plan = routine.statementLayout(0, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.NEXT_ID}");
		assertThat(plan.arguments()).isEmpty();
	}

	@Test
	@DisplayName("a JSON with driver 19: its carrier's placeholder and return value, the positions unchanged")
	void json_carrier() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "ECHO", List.of(returns("JSON"),
				parameter(1, "P_DOC", "JSON", "IN", false)), false);

		StatementLayout plan = routine.statementLayout(1, true, DRIVER_19);

		assertThat(plan.statement().sql()).isEqualTo("{? = call JSON_SERIALIZE(SHOP.DOCS_PKG.ECHO(P_DOC => JSON(?)) RETURNING CLOB)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.arguments()).containsExactly(new Positions(2, Positions.NONE));
	}

	@Test
	@DisplayName("a name created in quotes stays in quotes")
	void quoted_names() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "fixturePkg", "doIt", List.of(
				parameter(1, "pValue", "NUMBER", "IN", false)), false);

		StatementLayout plan = routine.statementLayout(1, false, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{call SHOP.\"fixturePkg\".\"doIt\"(\"pValue\" => ?)}");
	}

	private static final Carriers DRIVER_23_ON_21C = Carriers.of(new DriverProfile(23, 21));

	private static RoutineMetadata booleans() {
		return new RoutineMetadata("SHOP", "FLAGS_PKG", "F", List.of(returns("PL/SQL BOOLEAN"),
				parameter(1, "A", "NUMBER", "IN", false), parameter(2, "O", "PL/SQL BOOLEAN", "OUT", false),
				parameter(3, "IO", "PL/SQL BOOLEAN", "IN/OUT", false), parameter(4, "T", "VARCHAR2", "OUT", false),
				parameter(5, "B", "PL/SQL BOOLEAN", "IN", false)), false);
	}

	@Test
	@DisplayName("a BOOLEAN that comes back with driver 23 before 23ai: an anonymous block, each value at its place")
	void boolean_block() {
		StatementLayout plan = booleans().statementLayout(5, true, DRIVER_23_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_2 BOOLEAN; penitent_3 BOOLEAN; penitent_r BOOLEAN;"
				+ " BEGIN penitent_3 := (? = 1);"
				+ " penitent_r := SHOP.FLAGS_PKG.F(A => ?, O => penitent_2, IO => penitent_3, T => ?, B => ?);"
				+ " ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;"
				+ " ? := CASE WHEN penitent_2 THEN 1 WHEN NOT penitent_2 THEN 0 END;"
				+ " ? := CASE WHEN penitent_3 THEN 1 WHEN NOT penitent_3 THEN 0 END; END;");
		// the IN OUT's input before the call; A, T and the BOOLEAN that only goes in at theirs; the outputs after it
		assertThat(plan.result()).isEqualTo(5);
		assertThat(plan.arguments()).containsExactly(new Positions(2, Positions.NONE), new Positions(Positions.NONE, 6), new Positions(1, 7),
				new Positions(Positions.NONE, 3), new Positions(4, Positions.NONE));
	}

	@Test
	@DisplayName("a BOOLEAN OUT of a function returning a NUMBER: the return value's bind before the arguments'")
	void boolean_block_with_another_return() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "G", List.of(returns("NUMBER"),
				parameter(1, "O", "PL/SQL BOOLEAN", "OUT", false), parameter(2, "A", "NUMBER", "IN", false)), false);

		StatementLayout plan = routine.statementLayout(2, true, DRIVER_23_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_1 BOOLEAN; BEGIN ? := SHOP.FLAGS_PKG.G(O => penitent_1, A => ?);"
				+ " ? := CASE WHEN penitent_1 THEN 1 WHEN NOT penitent_1 THEN 0 END; END;");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.arguments()).containsExactly(new Positions(Positions.NONE, 3), new Positions(2, Positions.NONE));
	}

	@Test
	@DisplayName("the direct call wherever the driver reads a NULL BOOLEAN right: driver 23 on 23ai, drivers 19 and 21")
	void boolean_direct() {
		for (DriverProfile profile : List.of(new DriverProfile(23, 23), new DriverProfile(19, 21),
				new DriverProfile(21, 19))) {
			StatementLayout plan = booleans().statementLayout(5, true, Carriers.of(profile));

			assertThat(plan.statement().sql()).as(profile.toString())
					.isEqualTo("{? = call SHOP.FLAGS_PKG.F(A => ?, O => ?, IO => ?, T => ?, B => ?)}");
		}
	}

	@Test
	@DisplayName("a BOOLEAN that only goes in: the direct call, with driver 23 before 23ai too")
	void boolean_in_only() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "S", List.of(returns("VARCHAR2"),
				parameter(1, "B", "PL/SQL BOOLEAN", "IN", false)), false);

		assertThat(routine.statementLayout(1, true, DRIVER_23_ON_21C).statement().sql()).isEqualTo("{? = call SHOP.FLAGS_PKG.S(B => ?)}");
	}

	private static final Carriers DRIVER_19_ON_21C = Carriers.of(new DriverProfile(19, 21));

	private static RoutineMetadata jsons() {
		return new RoutineMetadata("SHOP", "DOCS_PKG", "F", List.of(returns("JSON"),
				parameter(1, "P_IN", "JSON", "IN", false), parameter(2, "N", "NUMBER", "IN", false),
				parameter(3, "P_OUT", "JSON", "OUT", false), parameter(4, "P_IO", "JSON", "IN/OUT", false),
				parameter(5, "T", "VARCHAR2", "OUT", false)), false);
	}

	@Test
	@DisplayName("a JSON that comes back with driver 19: an anonymous block with a JSON variable; the return value and"
			+ " the IN keep their carrier's conversion inside it")
	void json_block() {
		StatementLayout plan = jsons().statementLayout(5, true, DRIVER_19_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_3 JSON; penitent_4 JSON;"
				+ " BEGIN penitent_4 := JSON(?);"
				+ " ? := JSON_SERIALIZE(SHOP.DOCS_PKG.F(P_IN => JSON(?), N => ?, P_OUT => penitent_3, P_IO => penitent_4,"
				+ " T => ?) RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_3 RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_4 RETURNING CLOB); END;");
		// the IN OUT's input before the call; the return value, the IN, N and T at theirs; the outputs after it
		assertThat(plan.result()).isEqualTo(2);
		assertThat(plan.arguments()).containsExactly(new Positions(3, Positions.NONE), new Positions(4, Positions.NONE), new Positions(Positions.NONE, 6),
				new Positions(1, 7), new Positions(Positions.NONE, 5));
	}

	@Test
	@DisplayName("a JSON OUT of a procedure with driver 19: the block, with no return value")
	void json_block_procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "P", List.of(
				parameter(1, "P_DOC", "JSON", "OUT", false)), false);

		StatementLayout plan = routine.statementLayout(1, false, DRIVER_19_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_1 JSON; BEGIN SHOP.DOCS_PKG.P(P_DOC => penitent_1);"
				+ " ? := JSON_SERIALIZE(penitent_1 RETURNING CLOB); END;");
		assertThat(plan.result()).isEqualTo(Positions.NONE);
		assertThat(plan.arguments()).containsExactly(new Positions(Positions.NONE, 1));
	}

	@Test
	@DisplayName("the direct call with drivers 21 and 23, which bind the JSON type itself")
	void json_direct() {
		for (DriverProfile profile : List.of(new DriverProfile(21, 21), new DriverProfile(23, 21),
				new DriverProfile(23, 23))) {
			StatementLayout plan = jsons().statementLayout(5, true, Carriers.of(profile));

			assertThat(plan.statement().sql()).as(profile.toString())
					.isEqualTo("{? = call SHOP.DOCS_PKG.F(P_IN => ?, N => ?, P_OUT => ?, P_IO => ?, T => ?)}");
		}
	}

	/**
	 * A routine that takes both JSON and BOOLEAN (#315). The two carriers that need a block never apply to the same
	 * call, JSON's only before driver 21 and BOOLEAN's only from driver 23 on: one type builds the block, and the other
	 * goes through its usual bind inside it.
	 */
	private static RoutineMetadata mixed() {
		return new RoutineMetadata("SHOP", "MIX_PKG", "F", List.of(returns("JSON"),
				parameter(1, "J_IN", "JSON", "IN", false), parameter(2, "B_IN", "PL/SQL BOOLEAN", "IN", false),
				parameter(3, "J_OUT", "JSON", "OUT", false), parameter(4, "B_OUT", "PL/SQL BOOLEAN", "OUT", false),
				parameter(5, "J_IO", "JSON", "IN/OUT", false), parameter(6, "B_IO", "PL/SQL BOOLEAN", "IN/OUT", false)),
				false);
	}

	private static RoutineMetadata mixedReturningBoolean() {
		return new RoutineMetadata("SHOP", "MIX_PKG", "G", List.of(returns("PL/SQL BOOLEAN"),
				parameter(1, "J_IO", "JSON", "IN/OUT", false), parameter(2, "B_OUT", "PL/SQL BOOLEAN", "OUT", false)),
				false);
	}

	@Test
	@DisplayName("JSON and BOOLEAN with driver 19 on 21c: the JSON's block, each BOOLEAN a bind of the call inside it")
	void mixed_json_block() {
		StatementLayout plan = mixed().statementLayout(6, true, DRIVER_19_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_3 JSON; penitent_5 JSON;"
				+ " BEGIN penitent_5 := JSON(?);"
				+ " ? := JSON_SERIALIZE(SHOP.MIX_PKG.F(J_IN => JSON(?), B_IN => ?, J_OUT => penitent_3, B_OUT => ?,"
				+ " J_IO => penitent_5, B_IO => ?) RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_3 RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_5 RETURNING CLOB); END;");
		assertThat(plan.result()).isEqualTo(2);
		assertThat(plan.arguments()).containsExactly(new Positions(3, Positions.NONE), new Positions(4, Positions.NONE), new Positions(Positions.NONE, 7),
				new Positions(Positions.NONE, 5), new Positions(1, 8), new Positions(6, 6));
	}

	@Test
	@DisplayName("JSON and BOOLEAN with driver 23 on 21c: the BOOLEAN's block, each JSON a bind of the call inside it")
	void mixed_boolean_block() {
		StatementLayout plan = mixed().statementLayout(6, true, DRIVER_23_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_4 BOOLEAN; penitent_6 BOOLEAN;"
				+ " BEGIN penitent_6 := (? = 1);"
				+ " ? := SHOP.MIX_PKG.F(J_IN => ?, B_IN => ?, J_OUT => ?, B_OUT => penitent_4, J_IO => ?,"
				+ " B_IO => penitent_6);"
				+ " ? := CASE WHEN penitent_4 THEN 1 WHEN NOT penitent_4 THEN 0 END;"
				+ " ? := CASE WHEN penitent_6 THEN 1 WHEN NOT penitent_6 THEN 0 END; END;");
		assertThat(plan.result()).isEqualTo(2);
		assertThat(plan.arguments()).containsExactly(new Positions(3, Positions.NONE), new Positions(4, Positions.NONE), new Positions(Positions.NONE, 5),
				new Positions(Positions.NONE, 7), new Positions(6, 6), new Positions(1, 8));
	}

	@Test
	@DisplayName("a BOOLEAN return value next to a JSON IN OUT: inside the JSON's block with driver 19, its own with 23")
	void mixed_returning_boolean() {
		StatementLayout json = mixedReturningBoolean().statementLayout(2, true, DRIVER_19_ON_21C);

		assertThat(json.statement().sql()).isEqualTo("DECLARE penitent_1 JSON; BEGIN penitent_1 := JSON(?);"
				+ " ? := SHOP.MIX_PKG.G(J_IO => penitent_1, B_OUT => ?);"
				+ " ? := JSON_SERIALIZE(penitent_1 RETURNING CLOB); END;");
		assertThat(json.result()).isEqualTo(2);
		assertThat(json.arguments()).containsExactly(new Positions(1, 4), new Positions(Positions.NONE, 3));

		StatementLayout bool = mixedReturningBoolean().statementLayout(2, true, DRIVER_23_ON_21C);

		assertThat(bool.statement().sql()).isEqualTo("DECLARE penitent_2 BOOLEAN; penitent_r BOOLEAN;"
				+ " BEGIN penitent_r := SHOP.MIX_PKG.G(J_IO => ?, B_OUT => penitent_2);"
				+ " ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;"
				+ " ? := CASE WHEN penitent_2 THEN 1 WHEN NOT penitent_2 THEN 0 END; END;");
		assertThat(bool.result()).isEqualTo(2);
		assertThat(bool.arguments()).containsExactly(new Positions(1, 1), new Positions(Positions.NONE, 3));
	}

	@Test
	@DisplayName("JSON and BOOLEAN: the direct call with driver 21, and with driver 23 on 23ai")
	void mixed_direct() {
		for (DriverProfile profile : List.of(new DriverProfile(21, 21), new DriverProfile(23, 23))) {
			assertThat(mixed().statementLayout(6, true, Carriers.of(profile)).statement().sql()).as(profile.toString())
					.isEqualTo("{? = call SHOP.MIX_PKG.F(J_IN => ?, B_IN => ?, J_OUT => ?, B_OUT => ?, J_IO => ?, B_IO => ?)}");
			assertThat(mixedReturningBoolean().statementLayout(2, true, Carriers.of(profile)).statement().sql())
					.as(profile.toString()).isEqualTo("{? = call SHOP.MIX_PKG.G(J_IO => ?, B_OUT => ?)}");
		}
	}
}
