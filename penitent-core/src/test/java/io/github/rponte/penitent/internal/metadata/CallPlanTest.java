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

		assertThat(plan.sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.PLACE(P_ID => ?, P_TOTAL => ?, P_NOTE => ?)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE), new Slot(Slot.NONE, 3), new Slot(4, 4));
	}

	@Test
	@DisplayName("a procedure: no return value, the first argument at 1")
	void procedure() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "CANCEL", List.of(
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_DONE", "VARCHAR2", "OUT", false)), false);

		CallPlan plan = routine.callPlan(2, false, DRIVER_23);

		assertThat(plan.sql()).isEqualTo("{call SHOP.ORDERS_PKG.CANCEL(P_ID => ?, P_DONE => ?)}");
		assertThat(plan.result()).isEqualTo(Slot.NONE);
		assertThat(plan.slots()).containsExactly(new Slot(1, Slot.NONE), new Slot(Slot.NONE, 2));
	}

	@Test
	@DisplayName("parameters left out, as their DEFAULT: only those the method gives are in the call and the plan")
	void defaults_left_out() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", null, "TOTAL_OF", List.of(returns("NUMBER"),
				parameter(1, "P_ID", "NUMBER", "IN", false), parameter(2, "P_TAX", "NUMBER", "IN", true)), false);

		CallPlan plan = routine.callPlan(1, true, DRIVER_23);

		assertThat(plan.sql()).isEqualTo("{? = call SHOP.TOTAL_OF(P_ID => ?)}");
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE));
	}

	@Test
	@DisplayName("no argument at all: no parentheses")
	void no_arguments() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "ORDERS_PKG", "NEXT_ID", List.of(returns("NUMBER")),
				false);

		CallPlan plan = routine.callPlan(0, true, DRIVER_23);

		assertThat(plan.sql()).isEqualTo("{? = call SHOP.ORDERS_PKG.NEXT_ID}");
		assertThat(plan.slots()).isEmpty();
	}

	@Test
	@DisplayName("a JSON with driver 19: its carrier's placeholder and return value, the positions unchanged")
	void json_carrier() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "DOCS_PKG", "ECHO", List.of(returns("JSON"),
				parameter(1, "P_DOC", "JSON", "IN", false)), false);

		CallPlan plan = routine.callPlan(1, true, DRIVER_19);

		assertThat(plan.sql()).isEqualTo("{? = call JSON_SERIALIZE(SHOP.DOCS_PKG.ECHO(P_DOC => JSON(?)) RETURNING CLOB)}");
		assertThat(plan.result()).isEqualTo(1);
		assertThat(plan.slots()).containsExactly(new Slot(2, Slot.NONE));
	}

	@Test
	@DisplayName("a name created in quotes stays in quotes")
	void quoted_names() {
		RoutineMetadata routine = new RoutineMetadata("SHOP", "fixturePkg", "doIt", List.of(
				parameter(1, "pValue", "NUMBER", "IN", false)), false);

		CallPlan plan = routine.callPlan(1, false, DRIVER_23);

		assertThat(plan.sql()).isEqualTo("{call SHOP.\"fixturePkg\".\"doIt\"(\"pValue\" => ?)}");
	}
}
