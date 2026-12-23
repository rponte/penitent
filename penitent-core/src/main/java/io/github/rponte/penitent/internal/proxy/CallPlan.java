package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * A call, compiled once for a method, what it calls and the connection's profile, and run on every call by
 * {@link PlanRun} (architecture decision 0003): the method and the {@link Source} it was compiled from; and, for each
 * argument, its {@link Slot}, and for the return value its target and carrier, what a call would otherwise resolve
 * again each time, from the method by reflection and from the description. {@link CallPlans} keeps it, and builds it
 * again when the description changes. What depends on the value, whether a text goes as a LOB and whether it is null,
 * is decided by each run.
 */
record CallPlan(Method method, Source source, List<Slot> slots, JavaTarget result, Carrier resultCarrier) {

	CallPlan {
		slots = List.copyOf(slots);
	}

	/** What a plan calls, which names the call in the log and in the messages, and gives the SQL. */
	sealed interface Source {

		/** The SQL the plan prepares. */
		String sql();
	}

	/**
	 * A routine, as the dictionary describes it, with its statement and each argument's positions, its
	 * {@link StatementLayout}.
	 */
	record Routine(RoutineMetadata routine, StatementLayout layout) implements Source {

		@Override
		public String sql() {
			return layout.statement().sql();
		}
	}

	/** The routine's source, of a plan compiled for one. */
	Routine routine() {
		return (Routine) source;
	}

	/**
	 * One argument: its Java parameter, its description, its positions, its {@code @PlsqlBoolean}, its converter, its
	 * Oracle type as the conversions decide by, for an {@code OUT} or an {@code IN OUT} the target its value is read
	 * into, and the carrier the connection's driver takes it through, or {@code null} where the driver binds it as it
	 * is.
	 */
	record Slot(Parameter java, Argument argument, StatementLayout.Positions positions, PlsqlBoolean literals,
			AppliedConverter converter, OracleScalar scalar, JavaTarget out, Carrier carrier) {
	}

	/**
	 * {@code method}'s plan for {@code routine}, its statement and positions {@code layout}, with the carriers of the
	 * connection's driver profile, which the plan is kept for.
	 */
	static CallPlan of(Method method, RoutineMetadata routine, StatementLayout layout, PlsqlConverters converters,
			Carriers carriers) {
		Parameter[] parameters = method.getParameters();
		List<Slot> slots = new ArrayList<>(parameters.length);
		for (int i = 0; i < parameters.length; i++) {
			slots.add(slot(method, parameters[i], routine.parameters().get(i), layout.argument(i), converters,
					carriers));
		}
		boolean returns = layout.result() != StatementLayout.Positions.NONE;
		return new CallPlan(method, new Routine(routine, layout), slots,
				returns ? JavaTarget.ofReturn(method, converters) : null,
				returns ? routine.returnValue().flatMap(carriers::of).orElse(null) : null);
	}

	/**
	 * The slot of {@code java}, {@code method}'s parameter that binds {@code argument} at {@code positions}; without a
	 * carrier when {@code carriers} is {@code null}, for a value that is written elsewhere, not bound.
	 */
	static Slot slot(Method method, Parameter java, Argument argument, StatementLayout.Positions positions,
			PlsqlConverters converters, Carriers carriers) {
		return new Slot(java, argument, positions, java.getAnnotation(PlsqlBoolean.class),
				RoutineMetadata.converterOf(method, java, converters), RoutineCall.scalarOf(argument),
				argument.isOut() ? JavaTarget.ofOut(method, java, argument, converters) : null,
				carriers == null ? null : carriers.of(argument).orElse(null));
	}
}
