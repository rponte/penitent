package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * Each method's call plan, built once for the description it comes from and the connection's driver (#160), instead
 * of on every call: building it was about a quarter of the library's time in a call and over a third of what it
 * allocated, measured with a driver that does nothing.
 *
 * <p><b>Per proxy</b>, beside the descriptions in {@link RoutineCall}: a discarded proxy takes its plans with it, and
 * there is at most one per method and driver profile. <b>By driver profile</b>, since one proxy may serve pools of
 * different drivers, and a driver may call the same routine with other SQL, as driver 19 does for Oracle's
 * {@code JSON} type.
 *
 * <p><b>Invalidated by the description's identity.</b> A routine described again, after a deploy changed it (#165), a
 * synonym pointed elsewhere, or a dictionary that could not be read, is a new {@link RoutineMetadata}: the plans kept
 * for the one before are not used, and nothing has to be cleared on each of those paths. An equal description read
 * again gets a plan of its own as well, the same as the one before, which costs one build. Types described again do
 * not change a plan, which depends on the routine's parameters and the driver only.
 *
 * <p>Two threads may build the same plan at once; the first stored wins, as in {@link Caches}. A plan, as a
 * {@link StatementLayout}, is immutable, and is shared by the calls on every thread.
 *
 * @param <P> the plan kept: what a method's call resolves once, from its description and the driver
 */
final class CallPlans<P> {

	/** A method's plans, for the description they were built from, by driver profile. */
	private record Plans<P>(RoutineMetadata routine, ConcurrentMap<DriverProfile, P> byProfile) {
	}

	private final ConcurrentMap<Method, Plans<P>> plans = new ConcurrentHashMap<>();

	/** {@code method}'s plan for {@code routine} and {@code profile}: the one kept, or built by {@code build}. */
	P of(Method method, RoutineMetadata routine, DriverProfile profile, Function<DriverProfile, P> build) {
		Plans<P> known = plans.get(method);
		if (known == null || known.routine() != routine) {
			known = plans.compute(method, (m, current) -> current != null && current.routine() == routine ? current
					: new Plans<>(routine, new ConcurrentHashMap<>()));
		}
		P plan = known.byProfile().get(profile);
		if (plan != null) {
			return plan;
		}
		P built = build.apply(profile);
		P raced = known.byProfile().putIfAbsent(profile, built);
		return raced != null ? raced : built;
	}
}
