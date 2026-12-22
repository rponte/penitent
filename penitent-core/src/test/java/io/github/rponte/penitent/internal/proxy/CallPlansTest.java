package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * A method's call plan, built once per description and driver profile (#160): a call reuses it, a description read
 * again, after a deploy (#165), gets a new one, and two drivers keep their own.
 */
class CallPlansTest {

	interface Shop {
		void place();

		void cancel();
	}

	private static final Method PLACE = method("place");
	private static final Method CANCEL = method("cancel");
	private static final DriverProfile DRIVER_23 = new DriverProfile(23, 23);
	private static final DriverProfile DRIVER_19 = new DriverProfile(19, 23);

	private final CallPlans<StatementLayout> plans = new CallPlans<>();
	private final AtomicInteger built = new AtomicInteger();

	/** Builds a new plan on each call, counting them, as {@link RoutineMetadata#statementLayout} does. */
	private final Function<DriverProfile, StatementLayout> build = profile -> {
		built.incrementAndGet();
		return new StatementLayout(null, StatementLayout.Positions.NONE, List.of());
	};

	@Test
	@DisplayName("a method's plan is built once for a description and a driver, and reused")
	void reused() {
		RoutineMetadata routine = routine("PLACE");

		StatementLayout first = plans.of(PLACE, routine, DRIVER_23, build);
		StatementLayout second = plans.of(PLACE, routine, DRIVER_23, build);

		assertThat(second).isSameAs(first);
		assertThat(built).hasValue(1);
	}

	@Test
	@DisplayName("a description read again gets a plan of its own, even equal to the one before")
	void described_again() {
		RoutineMetadata before = routine("PLACE");
		RoutineMetadata again = routine("PLACE");
		StatementLayout first = plans.of(PLACE, before, DRIVER_23, build);

		StatementLayout second = plans.of(PLACE, again, DRIVER_23, build);

		assertThat(again).isEqualTo(before);
		assertThat(second).isNotSameAs(first);
		assertThat(built).hasValue(2);
		// and the new one is kept
		assertThat(plans.of(PLACE, again, DRIVER_23, build)).isSameAs(second);
		assertThat(built).hasValue(2);
	}

	@Test
	@DisplayName("two drivers on one proxy keep a plan each")
	void two_drivers() {
		RoutineMetadata routine = routine("PLACE");

		StatementLayout for23 = plans.of(PLACE, routine, DRIVER_23, build);
		StatementLayout for19 = plans.of(PLACE, routine, DRIVER_19, build);

		assertThat(for19).isNotSameAs(for23);
		assertThat(plans.of(PLACE, routine, DRIVER_23, build)).isSameAs(for23);
		assertThat(plans.of(PLACE, routine, DRIVER_19, build)).isSameAs(for19);
		assertThat(built).hasValue(2);
	}

	@Test
	@DisplayName("each method keeps its own plan")
	void two_methods() {
		StatementLayout place = plans.of(PLACE, routine("PLACE"), DRIVER_23, build);
		StatementLayout cancel = plans.of(CANCEL, routine("CANCEL"), DRIVER_23, build);

		assertThat(cancel).isNotSameAs(place);
		assertThat(built).hasValue(2);
	}

	@Test
	@DisplayName("the driver profile is the one the builder gets")
	void builds_for_the_profile() {
		DriverProfile[] given = new DriverProfile[1];

		plans.of(PLACE, routine("PLACE"), DRIVER_19, profile -> {
			given[0] = profile;
			return new StatementLayout(null, StatementLayout.Positions.NONE, List.of());
		});

		assertThat(given[0]).isEqualTo(DRIVER_19);
	}

	private static RoutineMetadata routine(String name) {
		return new RoutineMetadata("SHOP", "ORDERS_PKG", name,
				List.of(new Argument(1, "P_ID", "NUMBER", "IN", null, null, null, false, null)), false, null);
	}

	private static Method method(String name) {
		try {
			return Shop.class.getMethod(name);
		} catch (NoSuchMethodException e) {
			throw new IllegalStateException(e);
		}
	}
}
