package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code @PlsqlParam} on a routine bound by position does not bind, so it is checked: it must name the parameter at
 * its position, or the method is refused, at the first call and in {@code validate}, instead of a wrong or stale
 * name passing without a word (#292).
 */
class PlsqlParamCheckedByPositionTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_PARAM_CHECK")
	interface Agrees {
		int twice(@PlsqlParam("P_VALUE") int value);

		@PlsqlRoutine("TWICE")
		int twiceInLowerCase(@PlsqlParam("p_value") int value);

		void halve(@PlsqlParam("P_VALUE") int value, @PlsqlParam("P_HALF") PlsqlOut<Integer> half);

		/** The version is chosen by the types, and the name is checked against the one chosen. */
		@PlsqlRoutine("KIND")
		String kindOfNumber(@PlsqlParam("P_NUMBER") int value);

		@PlsqlRoutine("KIND")
		String kindOfText(@PlsqlParam("P_TEXT") String value);
	}

	@PlsqlPackage("FIXTURE_PARAM_CHECK")
	interface Disagrees {
		int twice(@PlsqlParam("P_VALEU") int value);
	}

	@PlsqlPackage("FIXTURE_PARAM_CHECK")
	interface DisagreesOnOut {
		void halve(@PlsqlParam("P_VALUE") int value, @PlsqlParam("P_DOUBLE") PlsqlOut<Integer> half);
	}

	/** Named the other version's parameter: the types chose the NUMBER one, whose parameter is P_NUMBER. */
	@PlsqlPackage("FIXTURE_PARAM_CHECK")
	interface DisagreesWithTheVersionChosen {
		@PlsqlRoutine("KIND")
		String kind(@PlsqlParam("P_TEXT") int value);
	}

	@PlsqlSchema
	interface Standalone {
		@PlsqlRoutine("FIXTURE_PARAM_CHECK_TWICE")
		int twice(@PlsqlParam("P_VALUE") int value);

		@PlsqlRoutine("FIXTURE_PARAM_CHECK_TWICE")
		int twiceMisnamed(@PlsqlParam("P_NUMBER") int value);
	}

	@Test
	@DisplayName("a @PlsqlParam that names the parameter at its position passes, in any case, IN and OUT")
	void agrees() {
		Agrees agrees = pkg(Agrees.class);
		PlsqlOut<Integer> half = new PlsqlOut<>();

		agrees.halve(10, half);

		assertThat(agrees.twice(2)).isEqualTo(4);
		assertThat(agrees.twiceInLowerCase(2)).isEqualTo(4);
		assertThat(half.get()).isEqualTo(5);
		assertThat(agrees.kindOfNumber(1)).isEqualTo("number");
		assertThat(agrees.kindOfText("x")).isEqualTo("text");
		assertThatCode(() -> PlsqlPackages.validate(agrees)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a @PlsqlParam that names another parameter is refused at the call, naming both")
	void disagrees() {
		assertThatThrownBy(() -> pkg(Disagrees.class).twice(2))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter value declares @PlsqlParam(\"P_VALEU\")")
				.hasMessageContaining("P_VALUE NUMBER")
				.hasMessageContaining("PENITENT_IT_CORE.FIXTURE_PARAM_CHECK.TWICE")
				.hasMessageContaining("PlsqlBind.BY_NAME");
	}

	@Test
	@DisplayName("and in validate, before any call")
	void disagrees_in_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Disagrees.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlParam(\"P_VALEU\")")
				.hasMessageContaining("P_VALUE NUMBER");
	}

	@Test
	@DisplayName("on an OUT parameter too")
	void disagrees_on_out() {
		assertThatThrownBy(() -> pkg(DisagreesOnOut.class).halve(10, new PlsqlOut<>()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter half declares @PlsqlParam(\"P_DOUBLE\")")
				.hasMessageContaining("P_HALF");
	}

	@Test
	@DisplayName("on an overload, against the version the types chose, not another version's names")
	void overload_checks_the_version_chosen() {
		assertThatThrownBy(() -> pkg(DisagreesWithTheVersionChosen.class).kind(1))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlParam(\"P_TEXT\")")
				.hasMessageContaining("P_NUMBER NUMBER");
	}

	@Test
	@DisplayName("on a standalone routine")
	void standalone() {
		Standalone standalone = pkg(Standalone.class);

		assertThat(standalone.twice(3)).isEqualTo(6);
		assertThatThrownBy(() -> standalone.twiceMisnamed(3))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlParam(\"P_NUMBER\")")
				.hasMessageContaining("P_VALUE NUMBER");
	}

	@Test
	@DisplayName("compiled without -parameters, the message names the parameter by its position")
	void without_parameters_flag(@TempDir Path dir) throws Exception {
		Class<?> twice = compileWithoutParametersFlag(dir, "check.Twice", """
				package check;

				@io.github.rponte.penitent.PlsqlPackage("FIXTURE_PARAM_CHECK")
				public interface Twice {
				    int twice(@io.github.rponte.penitent.PlsqlParam("P_VALUE") int value);

				    @io.github.rponte.penitent.PlsqlRoutine("TWICE")
				    int misnamed(@io.github.rponte.penitent.PlsqlParam("P_VALEU") int value);
				}
				""");
		Object proxy = PlsqlPackages.create(twice, DATA_SOURCE);

		assertThat(twice.getMethod("twice", int.class).invoke(proxy, 2)).isEqualTo(4);
		assertThatThrownBy(() -> twice.getMethod("misnamed", int.class).invoke(proxy, 2))
				.cause()
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter #1 declares @PlsqlParam(\"P_VALEU\")")
				.hasMessageContaining("P_VALUE NUMBER");
	}

	private static Class<?> compileWithoutParametersFlag(Path dir, String name, String source)
			throws IOException, ClassNotFoundException {
		Path file = dir.resolve(name.replace('.', '/') + ".java");
		Files.createDirectories(file.getParent());
		Files.writeString(file, source, StandardCharsets.UTF_8);

		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		int status = compiler.run(null, null, null, List.of("-d", dir.toString(), "-classpath",
				System.getProperty("java.class.path"), file.toString()).toArray(String[]::new));
		if (status != 0) {
			throw new IllegalStateException("the test interface did not compile");
		}
		URLClassLoader loader = new URLClassLoader(new URL[] { dir.toUri().toURL() },
				PlsqlParamCheckedByPositionTest.class.getClassLoader());
		return loader.loadClass(name);
	}
}
