package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.CallPlan.Slot;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * The plan of a direct call (#230): its SQL, and where each value is bound and read, the same as the positions every
 * call had before the plan, one per argument after the return value's, so that the refactor changes nothing. Without a
 * database: the routine is described by hand.
 */
class CallPlanTest {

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

		CallPlan plan = routine.callPlan(3, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.PLACE(P_ID => ?, P_TOTAL => ?, P_NOTE => ?)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE), new Slot(Slot.NONE, 3), new Slot(4, 4));
	}

	@Test
	@DisplayName("a procedure: no return value, the first argument at 1")
	void procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "CANCEL", List.of(
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_DONE", "VARCHAR2", "OUT", false)), false);

		CallPlan plan = routine.callPlan(2, false, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{call SHOP.ORDERS_PKG.CANCEL(P_ID => ?, P_DONE => ?)}");
		assertThat(plan.result()).isEqualTo(Slot.NONE);
		assertThat(plan.slots()).containsExactly(new Slot(1, Slot.NONE), new Slot(Slot.NONE, 2));
	}

	@Test
	@DisplayName("parameters left out, as their DEFAULT: only those the method gives are in the call and the plan")
	void defaults_left_out() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", null, "TOTAL_OF", List.of(returns("NUMBER"),
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_TAX", "NUMBER", "IN", true)), false);

		CallPlan plan = routine.callPlan(1, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.TOTAL_OF(P_ID => ?)}");
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE));
	}

	@Test
	@DisplayName("no argument at all: no parentheses")
	void no_arguments() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "NEXT_ID", List.of(returns("NUMBER")),
				false);

		CallPlan plan = routine.callPlan(0, true, DRIVER_23);

		assertThat(plan.statement().sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.NEXT_ID}");
		assertThat(plan.slots()).isEmpty();
	}

	@Test
	@DisplayName("a JSON with driver 19: its carrier's placeholder and return value, the positions unchanged")
	void json_carrier() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "ECHO", List.of(returns("JSON"),
				parameter(1, "P_DOC", "JSON", "IN", false)), false);

		CallPlan plan = routine.callPlan(1, true, DRIVER_19);

		assertThat(plan.statement().sql()).isEqualTo("{? = call JSON_SERIALIZE(SHOP.DOCS_PKG.ECHO(P_DOC => JSON(?)) RETURNING CLOB)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE));
	}

	@Test
	@DisplayName("a name created in quotes stays in quotes")
	void quoted_names() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "fixturePkg", "doIt", List.of(
				parameter(1, "pValue", "NUMBER", "IN", false)), false);

		CallPlan plan = routine.callPlan(1, false, DRIVER_23);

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
		CallPlan plan = booleans().callPlan(5, true, DRIVER_23_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_2 BOOLEAN; penitent_3 BOOLEAN; penitent_r BOOLEAN;"
				+ " BEGIN penitent_3 := CASE ? WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;"
				+ " penitent_r := SHOP.FLAGS_PKG.F(A => ?, O => penitent_2, IO => penitent_3, T => ?, B => ?);"
				+ " ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;"
				+ " ? := CASE WHEN penitent_2 THEN 1 WHEN NOT penitent_2 THEN 0 END;"
				+ " ? := CASE WHEN penitent_3 THEN 1 WHEN NOT penitent_3 THEN 0 END; END;");
		// the IN OUT's input before the call; A, T and the BOOLEAN that only goes in at theirs; the outputs after it
		assertThat(plan.result()).isEqualTo(5);
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE), new Slot(Slot.NONE, 6), new Slot(1, 7),
				new Slot(Slot.NONE, 3), new Slot(4, Slot.NONE));
	}

	@Test
	@DisplayName("a BOOLEAN OUT of a function returning a NUMBER: the return value's bind before the arguments'")
	void boolean_block_with_another_return() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "G", List.of(returns("NUMBER"),
				parameter(1, "O", "PL/SQL BOOLEAN", "OUT", false), parameter(2, "A", "NUMBER", "IN", false)), false);

		CallPlan plan = routine.callPlan(2, true, DRIVER_23_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_1 BOOLEAN; BEGIN ? := SHOP.FLAGS_PKG.G(O => penitent_1, A => ?);"
				+ " ? := CASE WHEN penitent_1 THEN 1 WHEN NOT penitent_1 THEN 0 END; END;");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.slots()).containsExactly(new Slot(Slot.NONE, 3), new Slot(2, Slot.NONE));
	}

	@Test
	@DisplayName("the direct call wherever the driver reads a NULL BOOLEAN right: driver 23 on 23ai, drivers 19 and 21")
	void boolean_direct() {
		for (DriverProfile profile : List.of(new DriverProfile(23, 23), new DriverProfile(19, 21),
				new DriverProfile(21, 19))) {
			CallPlan plan = booleans().callPlan(5, true, Carriers.of(profile));

			assertThat(plan.statement().sql()).as(profile.toString())
					.isEqualTo("{? = call SHOP.FLAGS_PKG.F(A => ?, O => ?, IO => ?, T => ?, B => ?)}");
		}
	}

	@Test
	@DisplayName("a BOOLEAN that only goes in: the direct call, with driver 23 before 23ai too")
	void boolean_in_only() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "FLAGS_PKG", "S", List.of(returns("VARCHAR2"),
				parameter(1, "B", "PL/SQL BOOLEAN", "IN", false)), false);

		assertThat(routine.callPlan(1, true, DRIVER_23_ON_21C).statement().sql()).isEqualTo("{? = call SHOP.FLAGS_PKG.S(B => ?)}");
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
		CallPlan plan = jsons().callPlan(5, true, DRIVER_19_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_3 JSON; penitent_4 JSON;"
				+ " BEGIN penitent_4 := JSON(?);"
				+ " ? := JSON_SERIALIZE(SHOP.DOCS_PKG.F(P_IN => JSON(?), N => ?, P_OUT => penitent_3, P_IO => penitent_4,"
				+ " T => ?) RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_3 RETURNING CLOB);"
				+ " ? := JSON_SERIALIZE(penitent_4 RETURNING CLOB); END;");
		// the IN OUT's input before the call; the return value, the IN, N and T at theirs; the outputs after it
		assertThat(plan.result()).isEqualTo(2);
		assertThat(plan.slots()).containsExactly(new Slot(3, Slot.NONE), new Slot(4, Slot.NONE), new Slot(Slot.NONE, 6),
				new Slot(1, 7), new Slot(Slot.NONE, 5));
	}

	@Test
	@DisplayName("a JSON OUT of a procedure with driver 19: the block, with no return value")
	void json_block_procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "P", List.of(
				parameter(1, "P_DOC", "JSON", "OUT", false)), false);

		CallPlan plan = routine.callPlan(1, false, DRIVER_19_ON_21C);

		assertThat(plan.statement().sql()).isEqualTo("DECLARE penitent_1 JSON; BEGIN SHOP.DOCS_PKG.P(P_DOC => penitent_1);"
				+ " ? := JSON_SERIALIZE(penitent_1 RETURNING CLOB); END;");
		assertThat(plan.result()).isEqualTo(Slot.NONE);
		assertThat(plan.slots()).containsExactly(new Slot(Slot.NONE, 1));
	}

	@Test
	@DisplayName("the direct call with drivers 21 and 23, which bind the JSON type itself")
	void json_direct() {
		for (DriverProfile profile : List.of(new DriverProfile(21, 21), new DriverProfile(23, 21),
				new DriverProfile(23, 23))) {
			CallPlan plan = jsons().callPlan(5, true, Carriers.of(profile));

			assertThat(plan.statement().sql()).as(profile.toString())
					.isEqualTo("{? = call SHOP.DOCS_PKG.F(P_IN => ?, N => ?, P_OUT => ?, P_IO => ?, T => ?)}");
		}
	}
}
