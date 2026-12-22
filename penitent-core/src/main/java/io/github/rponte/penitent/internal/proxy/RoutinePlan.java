package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.metadata.CallPlan;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * What a routine's call resolves once, for a method, the routine's description and the connection's profile
 * (architecture decision 0003, step 2): the statement and each argument's positions, the {@link CallPlan}; and, for
 * each argument and the return value, what a call resolved again on every call before, from the method by reflection
 * and from the description. {@link CallPlans} keeps it, and builds it again when the description changes. What depends
 * on the value, whether a text goes as a LOB and whether it is null, is decided by each call.
 */
record RoutinePlan(CallPlan call, List<ArgumentPlan> arguments, JavaTarget result) {

	RoutinePlan {
		arguments = List.copyOf(arguments);
	}

	/**
	 * One argument: its Java parameter, its description, its positions, its {@code @PlsqlBoolean}, its converter, its
	 * Oracle type as the conversions decide by, and, for an {@code OUT} or an {@code IN OUT}, the target its value is
	 * read into.
	 */
	record ArgumentPlan(Parameter java, Argument argument, CallPlan.Slot slot, PlsqlBoolean literals,
			AppliedConverter converter, OracleScalar scalar, JavaTarget out) {
	}

	/** {@code method}'s plan for {@code routine}, its statement and positions {@code call}. */
	static RoutinePlan of(Method method, RoutineMetadata routine, CallPlan call, PlsqlConverters converters) {
		Parameter[] parameters = method.getParameters();
		List<ArgumentPlan> arguments = new ArrayList<>(parameters.length);
		for (int i = 0; i < parameters.length; i++) {
			arguments.add(argument(method, parameters[i], routine.parameters().get(i), call.slot(i), converters));
		}
		JavaTarget result = call.result() == CallPlan.Slot.NONE ? null : JavaTarget.ofReturn(method, converters);
		return new RoutinePlan(call, arguments, result);
	}

	/** The plan of {@code java}, {@code method}'s parameter that binds {@code argument} at {@code slot}. */
	static ArgumentPlan argument(Method method, Parameter java, Argument argument, CallPlan.Slot slot,
			PlsqlConverters converters) {
		return new ArgumentPlan(java, argument, slot, java.getAnnotation(PlsqlBoolean.class),
				RoutineMetadata.converterOf(method, java, converters), RoutineCall.scalarOf(argument),
				argument.isOut() ? JavaTarget.ofOut(method, java, argument, converters) : null);
	}
}
