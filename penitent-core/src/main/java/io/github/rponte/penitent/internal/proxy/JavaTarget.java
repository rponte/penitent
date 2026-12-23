package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ScalarCodec.ValueConversion;
import io.github.rponte.penitent.internal.metadata.OutParameters;
import io.github.rponte.penitent.internal.metadata.ReturnType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * Where a value returned by the database lands in Java: the method's return value or a
 * {@link PlsqlOut}. {@code generic} gives the {@code E} of a {@code List<E>}. {@code literals} is its
 * {@code @PlsqlBoolean}, which a collection's elements resolve their strategy with, by their type (#457).
 */
record JavaTarget(String description, Class<?> type, java.lang.reflect.Type generic, ValueConversion conversion,
		AppliedConverter converter, PlsqlBoolean literals) {

	static JavaTarget ofReturn(Method method, PlsqlConverters converters) {
		return new JavaTarget("the return value", ReturnType.of(method), ReturnType.genericOf(method),
				returnConversion(method), RoutineMetadata.converterOfReturn(method, converters),
				method.getAnnotation(PlsqlBoolean.class));
	}

	static JavaTarget ofOut(Method method, java.lang.reflect.Parameter parameter, Argument argument,
			PlsqlConverters converters) {
		return new JavaTarget(argument.name(),
				OutParameters.valueClassOf(parameter), OutParameters.valueTypeOf(parameter),
				ValueConversion.from(parameter.getAnnotation(PlsqlBoolean.class)),
				RoutineMetadata.converterOf(method, parameter, converters), parameter.getAnnotation(PlsqlBoolean.class));
	}

	/** A block's {@code PlsqlOut}, which has no argument in the dictionary: its converter is the one it was bound with. */
	static JavaTarget ofBlockOutput(java.lang.reflect.Parameter parameter, String name, AppliedConverter converter) {
		return new JavaTarget("parameter " + name, OutParameters.valueClassOf(parameter),
				OutParameters.valueTypeOf(parameter), ValueConversion.from(parameter.getAnnotation(PlsqlBoolean.class)),
				converter, parameter.getAnnotation(PlsqlBoolean.class));
	}

	/** The literals of a returned boolean: the method's, or the default for the received value. */
	static ValueConversion returnConversion(Method method) {
		return ValueConversion.from(method.getAnnotation(PlsqlBoolean.class));
	}
}
