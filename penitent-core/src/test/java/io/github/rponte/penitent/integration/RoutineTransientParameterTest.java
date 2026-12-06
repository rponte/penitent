package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code @PlsqlTransient} on a routine's parameter is refused, by {@code validate} and before the first call alike, on
 * every kind of routine: a routine's call passes every parameter of the method, so one it would leave out only a
 * {@code @PlsqlBlock} can have (#352). A package's function and procedure, and a standalone function and procedure, the
 * schema's own routines, by position and by name, with an {@code OUT}, without arguments, and on the {@code PlsqlOut}
 * itself. Each would run if it got that far: none does.
 */
class RoutineTransientParameterTest extends OracleIntegrationTest {

	private static final String REFUSED = "is @PlsqlTransient, which only a @PlsqlBlock method takes: a routine's call"
			+ " passes every parameter; remove the parameter, or the mark";

	@PlsqlPackage("FIXTURE_SCALARS")
	interface PackageFunction {
		BigDecimal echoNumber(BigDecimal value, @PlsqlTransient String reason);
	}

	@PlsqlPackage("FIXTURE_SCALARS")
	interface PackageProcedure {
		void register(Long id, String description, @PlsqlTransient String reason);
	}

	@PlsqlPackage(value = "FIXTURE_SCALARS", bind = PlsqlBind.BY_NAME)
	interface PackageByName {
		BigDecimal echoNumber(BigDecimal value, @PlsqlTransient String reason);
	}

	@PlsqlSchema
	interface StandaloneFunction {
		BigDecimal fixtureStandaloneFunction(BigDecimal value, @PlsqlTransient String reason);
	}

	@PlsqlSchema
	interface StandaloneNamedByRoutine {
		@PlsqlRoutine("FIXTURE_STANDALONE_FUNCTION")
		BigDecimal echo(@PlsqlTransient String reason, BigDecimal value);
	}

	@PlsqlSchema(bind = PlsqlBind.BY_NAME)
	interface StandaloneByName {
		BigDecimal fixtureStandaloneFunction(BigDecimal value, @PlsqlTransient String reason);
	}

	@PlsqlSchema
	interface StandaloneProcedureWithOut {
		void fixtureStandaloneProcedure(BigDecimal value, PlsqlOut<BigDecimal> result, @PlsqlTransient String reason);
	}

	@PlsqlSchema
	interface StandaloneTransientOut {
		void fixtureStandaloneProcedure(BigDecimal value, @PlsqlTransient PlsqlOut<BigDecimal> result);
	}

	@PlsqlSchema
	interface StandaloneWithoutArguments {
		void fixtureStandaloneNoop(@PlsqlTransient String reason);
	}

	/** Refused by {@code validate} and by the first call with the same message, the type's name ahead in validate's. */
	private static <T> String refusedAlike(Class<T> type, Consumer<T> firstCall) {
		PlsqlMappingException validated = catchThrowableOfType(PlsqlMappingException.class,
				() -> PlsqlPackages.validate(PlsqlPackages.create(type, DATA_SOURCE)));
		PlsqlMappingException called = catchThrowableOfType(PlsqlMappingException.class,
				() -> firstCall.accept(PlsqlPackages.create(type, DATA_SOURCE)));
		assertThat(validated).as("validate").isNotNull();
		assertThat(called).as("the first call").isNotNull();
		assertThat(validated.getMessage()).isEqualTo(type.getName() + "." + called.getMessage());
		return called.getMessage();
	}

	@Test
	@DisplayName("a package's function, by position")
	void package_function() {
		assertThat(refusedAlike(PackageFunction.class, r -> r.echoNumber(BigDecimal.ONE, "x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a package's procedure, by position")
	void package_procedure() {
		assertThat(refusedAlike(PackageProcedure.class, r -> r.register(1L, "x", "y")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a package's function, by name")
	void package_by_name() {
		assertThat(refusedAlike(PackageByName.class, r -> r.echoNumber(BigDecimal.ONE, "x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a standalone function, by position")
	void standalone_function() {
		assertThat(refusedAlike(StandaloneFunction.class, r -> r.fixtureStandaloneFunction(BigDecimal.ONE, "x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a standalone function named by @PlsqlRoutine, the mark on its first parameter")
	void standalone_named_by_routine() {
		assertThat(refusedAlike(StandaloneNamedByRoutine.class, r -> r.echo("x", BigDecimal.ONE)))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a standalone function, by name")
	void standalone_by_name() {
		assertThat(refusedAlike(StandaloneByName.class, r -> r.fixtureStandaloneFunction(BigDecimal.ONE, "x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("a standalone procedure with an OUT")
	void standalone_procedure_with_out() {
		assertThat(refusedAlike(StandaloneProcedureWithOut.class,
				r -> r.fixtureStandaloneProcedure(BigDecimal.ONE, new PlsqlOut<>(), "x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("the mark on the PlsqlOut itself")
	void standalone_transient_out() {
		assertThat(refusedAlike(StandaloneTransientOut.class,
				r -> r.fixtureStandaloneProcedure(BigDecimal.ONE, new PlsqlOut<>())))
				.contains("parameter result " + REFUSED);
	}

	@Test
	@DisplayName("a standalone procedure without arguments: refused for the mark, before its arity")
	void standalone_without_arguments() {
		assertThat(refusedAlike(StandaloneWithoutArguments.class, r -> r.fixtureStandaloneNoop("x")))
				.contains("parameter reason " + REFUSED);
	}

	@Test
	@DisplayName("compiled without -parameters, the refusal names the parameter by its position")
	void without_parameters_flag(@TempDir Path dir) throws Exception {
		Class<?> standalone = BlockUnusedParameterTest.compileWithoutParametersFlag(dir, "unnamed.Standalone", """
				package unnamed;

				import io.github.rponte.penitent.*;

				@PlsqlSchema
				public interface Standalone {
				    java.math.BigDecimal fixtureStandaloneFunction(java.math.BigDecimal value, @PlsqlTransient String reason);
				}
				""");
		Object proxy = PlsqlPackages.create(standalone, DATA_SOURCE);

		assertThatThrownBy(() -> PlsqlPackages.validate(proxy))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter #2 " + REFUSED);
		assertThatThrownBy(() -> standalone.getMethod("fixtureStandaloneFunction", BigDecimal.class, String.class)
				.invoke(proxy, BigDecimal.ONE, "x"))
				.cause()
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter #2 " + REFUSED);
	}
}
