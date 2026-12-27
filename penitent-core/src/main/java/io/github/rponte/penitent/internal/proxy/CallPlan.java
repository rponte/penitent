package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.internal.binding.ArrayBinder;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.Where;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.Carriers;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.StatementLayout;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * A call, compiled once for a method, what it calls and the connection's profile, and run on every call by
 * {@link PlanRun} (architecture decision 0003): the method and the {@link Source} it was compiled from; and a
 * {@link Slot} for each value it sends or reads, and for its result, what a call would otherwise resolve again each
 * time, from the method by reflection and from the description. {@link CallPlans} keeps it, and builds it
 * again when the description changes. What depends on the value, whether a text goes as a LOB and whether it is null,
 * is decided by each run.
 */
record CallPlan(Method method, Source source, List<Slot> slots, Slot result) {

	CallPlan {
		slots = List.copyOf(slots);
	}

	/** What a plan calls, which names the call in the log and in the messages, and gives the SQL. */
	sealed interface Source {

		/** The SQL the plan prepares. */
		String sql();

		/** The call's name, in the messages: the routine's qualified name, or the block's method. */
		String name();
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

		@Override
		public String name() {
			return routine.qualifiedName();
		}
	}

	/**
	 * An anonymous block, its text and its placeholders as {@link BlockMetadata} reads them, and its name in the
	 * messages, as {@code the block of Orders.place}: a block has no name of its own.
	 */
	record Block(BlockMetadata block, String name) implements Source {

		@Override
		public String sql() {
			return block.sql();
		}
	}

	/** The routine's source, of a plan compiled for one. */
	Routine routine() {
		return (Routine) source;
	}

	/**
	 * A value the call sends or reads, at {@link #index}, the Java argument's, or {@link #RESULT} for the return value.
	 * A routine's slot binds and reads by its description, a block's by the type it declares or its Java type; decision
	 * 0002's {@code OracleType} makes the two kinds one (#550).
	 */
	sealed interface Slot {

		/** The index of the result's slot, which has no Java argument. */
		int RESULT = -1;

		/** The Java argument's index, or {@link #RESULT}. */
		int index();

		/** Whether it is read back after the round trip: an {@code OUT}, an {@code IN OUT}, or the result. */
		boolean output();

		/** Its name, as the log shows it: the argument's, or the block's placeholder's. */
		String name();
	}

	/**
	 * A routine's argument, or its return value: its index, its Java parameter ({@code null} for the return value), its
	 * description, its positions, its {@code @PlsqlBoolean}, its converter, its Oracle type as the conversions decide
	 * by, for an {@code OUT}, an {@code IN OUT} or the return value the target its value is read into, the carrier the
	 * connection's driver takes it through, or {@code null} where the driver binds it as it is, and, for a scalar, how a
	 * boolean crosses it (#457), or {@code null} for a composite, a collection or a cursor.
	 */
	record RoutineSlot(int index, Parameter java, Argument argument, StatementLayout.Positions positions,
			PlsqlBoolean literals, AppliedConverter converter, OracleScalar scalar, JavaTarget out, Carrier carrier,
			BooleanStrategy flag, Where where, OracleType type, ArrayBinder.Held arrays) implements Slot {

		@Override
		public boolean output() {
			return out != null;
		}

		@Override
		public String name() {
			return argument.name();
		}
	}

	/**
	 * A block's value, a parameter's or {@code :result}: the Java argument's index, or {@link Slot#RESULT}; its Java
	 * parameter ({@code null} for {@code :result}); its placeholder's name and position; whether it is an output, a
	 * {@code PlsqlOut} or {@code :result}, and a cursor; its {@code @PlsqlBoolean}; its converter; the class it is sent
	 * or read as, through the converter; the class and type it carries, the {@code T} of a {@code PlsqlOut<T>}; the
	 * Oracle type it declares, by {@code @PlsqlType} or {@code resultType}, or {@code null}, resolved by each run in the
	 * session's schema; the target an output is read into; and a scalar's type, the one its Java type maps to
	 * ({@link #blockTypeOf}), or {@code null} for a cursor and a declared type. A block has no dictionary: this is all
	 * it knows of a value (#550, #601).
	 */
	record BlockSlot(int index, Parameter java, String name, int position, boolean output, boolean cursor,
			PlsqlBoolean literals, AppliedConverter converter, Class<?> sent, Class<?> carried,
			java.lang.reflect.Type carriedGeneric, String declaredType, JavaTarget out, OracleType type,
			BooleanStrategy flag, ArrayBinder.Held arrays) implements Slot {
	}

	/**
	 * A block's scalar's type, which has no dictionary to say it: the one its Java type, {@code javaType}, maps to, as
	 * the plan is compiled, whose SQL code registers an output (#601). This is the only place in the library where a
	 * type comes from Java. A {@code Boolean} is PL/SQL's {@code BOOLEAN}, unless {@code literals}: then a text, as
	 * the block binds and registers it. A number, or a primitive, is a {@code NUMBER}; anything else not named is a
	 * text.
	 */
	static OracleType blockTypeOf(Class<?> javaType, boolean literals) {
		return OracleType.of(OracleScalar.of(blockTypeName(javaType, literals)));
	}

	private static String blockTypeName(Class<?> javaType, boolean literals) {
		if (javaType == boolean.class || javaType == Boolean.class) {
			return literals ? "VARCHAR2" : "PL/SQL BOOLEAN";
		}
		if (javaType == io.github.rponte.penitent.json.PlsqlJson.class) {
			return "JSON";
		}
		if (javaType == java.time.LocalDate.class || javaType == java.sql.Date.class) {
			return "DATE";
		}
		if (javaType == java.time.LocalDateTime.class) {
			return "TIMESTAMP";
		}
		if (javaType == java.time.OffsetDateTime.class || javaType == java.time.ZonedDateTime.class
				|| javaType == java.time.Instant.class) {
			return "TIMESTAMP WITH TIME ZONE";
		}
		if (Number.class.isAssignableFrom(javaType) || javaType.isPrimitive()) {
			return "NUMBER";
		}
		return "VARCHAR2";
	}

	/**
	 * How a boolean crosses a block's scalar, which has no dictionary type: PL/SQL's {@code BOOLEAN}, unless
	 * {@code literals} declares a literal, which makes it a text, as the block registers and binds it (#457, #553).
	 */
	static BooleanStrategy blockFlagOf(PlsqlBoolean literals) {
		return BooleanStrategy.declaresLiterals(literals) ? BooleanStrategy.text(literals)
				: BooleanStrategy.nativeBoolean(literals);
	}

	/** The block's source, of a plan compiled for one. */
	Block block() {
		return (Block) source;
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
			slots.add(slot(i, method, parameters[i], routine.parameters().get(i), layout.argument(i), converters,
					carriers, routine));
		}
		RoutineSlot result = null;
		if (layout.result() != StatementLayout.Positions.NONE) {
			Argument returned = routine.returnValue().orElseThrow();
			result = new RoutineSlot(Slot.RESULT, null, returned,
					new StatementLayout.Positions(StatementLayout.Positions.NONE, layout.result()),
					method.getAnnotation(PlsqlBoolean.class), null, RoutineCall.scalarOf(returned),
					JavaTarget.ofReturn(method, converters), carriers.of(returned).orElse(null),
					flagOf(returned, method.getAnnotation(PlsqlBoolean.class)),
					new Where.ReturnValue(routine.qualifiedName()), typeOf(RoutineCall.scalarOf(returned)),
					new ArrayBinder.Held());
		}
		return new CallPlan(method, new Routine(routine, layout), slots, result);
	}

	/**
	 * The slot of {@code java}, {@code method}'s {@code index}-th parameter, that binds {@code argument} at
	 * {@code positions}; without a carrier when {@code carriers} is {@code null}, for a value that is written elsewhere,
	 * not bound.
	 */
	static RoutineSlot slot(int index, Method method, Parameter java, Argument argument,
			StatementLayout.Positions positions, PlsqlConverters converters, Carriers carriers, RoutineMetadata routine) {
		return new RoutineSlot(index, java, argument, positions, java.getAnnotation(PlsqlBoolean.class),
				RoutineMetadata.converterOf(method, java, converters), RoutineCall.scalarOf(argument),
				argument.isOut() ? JavaTarget.ofOut(method, java, argument, converters) : null,
				carriers == null ? null : carriers.of(argument).orElse(null),
				flagOf(argument, java.getAnnotation(PlsqlBoolean.class)),
				new Where.Parameter(argument.name(), routine.qualifiedName()), typeOf(RoutineCall.scalarOf(argument)),
				new ArrayBinder.Held());
	}

	/**
	 * The positions, in the dictionary, of {@code method}'s {@code INDEX BY} arguments that Java declares a
	 * {@code Map}, read with their keys (#227): a parameter, the value of a {@code PlsqlOut}, and the return value, 0.
	 */
	static java.util.Set<Integer> keyedOf(Method method, RoutineMetadata routine) {
		java.util.Set<Integer> keyed = new java.util.HashSet<>();
		Parameter[] parameters = method.getParameters();
		for (int i = 0; i < parameters.length && i < routine.parameters().size(); i++) {
			Argument argument = routine.parameters().get(i);
			Class<?> declared = io.github.rponte.penitent.internal.metadata.OutParameters.isDeclaredBy(parameters[i])
					? io.github.rponte.penitent.internal.metadata.OutParameters.valueClassOf(parameters[i])
					: parameters[i].getType();
			if (argument.isIndexBy() && declared != null && java.util.Map.class.isAssignableFrom(declared)) {
				keyed.add(argument.position());
			}
		}
		routine.returnValue().filter(Argument::isIndexBy)
				.filter(returned -> java.util.Map.class.isAssignableFrom(
						io.github.rponte.penitent.internal.metadata.ReturnType.of(method)))
				.ifPresent(returned -> keyed.add(returned.position()));
		return keyed;
	}

	/** The type of a slot's description, resolved once, with the plan: a call asks the slot's (#582). */
	private static OracleType typeOf(OracleScalar scalar) {
		return scalar == null ? null : OracleType.of(scalar);
	}

	/**
	 * How a boolean crosses {@code argument}, a scalar, by its type and {@code literals}; {@code null} for a composite,
	 * a collection or a cursor, whose elements and attributes have their own. A number's literal that is not a number
	 * is refused, naming the argument.
	 */
	static BooleanStrategy flagOf(Argument argument, PlsqlBoolean literals) {
		if (argument.isStruct() || argument.isCollection() || argument.isCursor()) {
			return null;
		}
		try {
			return BooleanStrategy.of(RoutineCall.scalarOf(argument), literals);
		} catch (ScalarCodec.ConversionException e) {
			throw new PlsqlMappingException(argument.name() + " is " + argument.dataType() + ", and " + e.getMessage(),
					e);
		}
	}
}
