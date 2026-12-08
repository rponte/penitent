package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.Events;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.mock.spring.EnablePlsqlMocks;

/**
 * A test that fails because its stub or its script does not compile fails alone (#346): its mocks end, its edition
 * is dropped, and the next test begins mocks of its own, which answer. Measured through each way a test begins and
 * ends the mocks: the JUnit 5 extension, Spring's {@code @EnablePlsqlMocks}, and {@code begin} and {@code end} by
 * hand.
 */
class FailedTestEndsMocksTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	/** A body of FREIGHTS that does not compile. */
	static final String BROKEN_BODY = """
			CREATE OR REPLACE PACKAGE BODY freights AS
			  FUNCTION calculate(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER IS
			  BEGIN
			    RETURN no_such_variable;
			  END calculate;
			END freights;
			/
			""";

	private static DataSource pool;
	static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
		// the Spring samples take EnablePlsqlMocksTest's application, whose DataSource is that test's pool
		EnablePlsqlMocksTest.pool = pool;
	}

	/** A stub whose body does not compile: it raises an exception the package does not declare. */
	static void stubThatDoesNotCompile(Freights mock) {
		when(mock.calculate("SP", "XX")).thenRaise(PlsqlError.declared("FREIGHTS", "NO_SUCH_ERROR"));
	}

	/** The failures of the tests that failed, each the first line of its message. */
	private static List<String> failures(Events events) {
		return events.failed().stream()
				.map(event -> event.getPayload(TestExecutionResult.class).orElseThrow().getThrowable().orElseThrow())
				.map(failure -> String.valueOf(failure.getMessage()).lines().findFirst().orElse(""))
				.toList();
	}

	/** The first test failed with its own error, and the second, which stubs and calls, passed. */
	private static void failedAlone(Events events) {
		events.assertStatistics(stats -> stats.started(2).failed(1).succeeded(1));
		assertThat(failures(events)).singleElement().asString().contains("does not compile");
		assertThat(TestKit.editionsLeft(pool)).isZero();
	}

	// ---------------------------------------------------------------- JUnit 5

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class ExtensionStub {

		@RegisterExtension
		static PlsqlMockExtension mocks = PlsqlMockExtension.on(() -> dataSource);

		@Test
		@Order(1)
		void fails() {
			stubThatDoesNotCompile(mocks.mock(Freights.class));
		}

		@Test
		@Order(2)
		void stubs() {
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("99"));

			assertThat(PlsqlPackages.create(Freights.class, dataSource).calculate("SP", "CE"))
					.isEqualByComparingTo("99");
		}
	}

	@Test
	@DisplayName("JUnit 5: a stub that does not compile fails its test alone, and the next test's mocks answer")
	void extension_stub() {
		failedAlone(TestKit.run(ExtensionStub.class));
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class ExtensionScript {

		@RegisterExtension
		static PlsqlMockExtension mocks = PlsqlMockExtension.on(() -> dataSource);

		@Test
		@Order(1)
		@PlsqlMockScript(scriptText = BROKEN_BODY)
		void fails() {
		}

		@Test
		@Order(2)
		void stubs() {
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("99"));

			assertThat(PlsqlPackages.create(Freights.class, dataSource).calculate("SP", "CE"))
					.isEqualByComparingTo("99");
		}
	}

	@Test
	@DisplayName("JUnit 5: a @PlsqlMockScript that does not compile fails its test alone, and the next test's mocks"
			+ " answer")
	void extension_script() {
		failedAlone(TestKit.run(ExtensionScript.class));
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class ExtensionScriptApplied {

		@RegisterExtension
		static PlsqlMockExtension mocks = PlsqlMockExtension.on(() -> dataSource);

		@Test
		@Order(1)
		void fails(PlsqlMocks running) {
			running.applyScriptText(BROKEN_BODY);
		}

		@Test
		@Order(2)
		void stubs() {
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("99"));

			assertThat(PlsqlPackages.create(Freights.class, dataSource).calculate("SP", "CE"))
					.isEqualByComparingTo("99");
		}
	}

	@Test
	@DisplayName("JUnit 5: a script applied in the test that does not compile fails its test alone, and the next"
			+ " test's mocks answer")
	void extension_script_in_the_test() {
		failedAlone(TestKit.run(ExtensionScriptApplied.class));
	}

	// ---------------------------------------------------------------- by hand

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class ByHandInBeforeEach {

		PlsqlMocks mocks;

		@BeforeEach
		void begin() {
			mocks = PlsqlMocks.on(dataSource);
			mocks.begin();
			stubThatDoesNotCompile(mocks.mock(Freights.class));
		}

		@AfterEach
		void end() {
			mocks.end();
		}

		@Test
		@Order(1)
		void first() {
		}

		@Test
		@Order(2)
		void second() {
		}
	}

	@Test
	@DisplayName("by hand: a stub in @BeforeEach that does not compile fails each test with its own error, not with"
			+ " mocks a test before left on")
	void by_hand_in_before_each() {
		Events events = TestKit.run(ByHandInBeforeEach.class);

		events.assertStatistics(stats -> stats.started(2).failed(2));
		assertThat(failures(events)).hasSize(2).allSatisfy(failure -> assertThat(failure).contains("does not compile"));
		assertThat(TestKit.editionsLeft(pool)).isZero();
	}

	@Test
	@DisplayName("by hand: after a stub that does not compile, end and a new begin, whose stub answers")
	void by_hand_in_a_row() {
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> stubThatDoesNotCompile(mocks.mock(Freights.class)))
					.hasMessageContaining("does not compile");
		}
		try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
			mocks.begin();
			when(mocks.mock(Freights.class).calculate("SP", "CE")).thenReturn(new BigDecimal("99"));

			assertThat(PlsqlPackages.create(Freights.class, dataSource).calculate("SP", "CE"))
					.isEqualByComparingTo("99");
		}
		assertThat(TestKit.editionsLeft(pool)).isZero();
	}

	// ---------------------------------------------------------------- Spring

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(EnablePlsqlMocksTest.Application.class)
	@EnablePlsqlMocks
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class SpringStub {

		@Autowired PlsqlMocks mocks;
		@Autowired EnablePlsqlMocksTest.Freights freights;

		@Test
		@Order(1)
		void fails() {
			when(mocks.mock(EnablePlsqlMocksTest.Freights.class).calculate("SP", "XX"))
					.thenRaise(PlsqlError.declared("FREIGHTS", "NO_SUCH_ERROR"));
		}

		@Test
		@Order(2)
		void stubs() {
			when(mocks.mock(EnablePlsqlMocksTest.Freights.class).calculate("SP", "CE"))
					.thenReturn(new BigDecimal("99"));

			assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("99");
		}
	}

	@UsesSpring
	@Test
	@DisplayName("Spring: a stub that does not compile fails its test alone, and the next test's mocks answer")
	void spring_stub() {
		failedAlone(TestKit.run(SpringStub.class));
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(EnablePlsqlMocksTest.Application.class)
	@EnablePlsqlMocks
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class SpringScript {

		@Autowired PlsqlMocks mocks;
		@Autowired EnablePlsqlMocksTest.Freights freights;

		@Test
		@Order(1)
		@PlsqlMockScript(scriptText = BROKEN_BODY)
		void fails() {
		}

		@Test
		@Order(2)
		void stubs() {
			when(mocks.mock(EnablePlsqlMocksTest.Freights.class).calculate("SP", "CE"))
					.thenReturn(new BigDecimal("99"));

			assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("99");
		}
	}

	@UsesSpring
	@Test
	@DisplayName("Spring: a @PlsqlMockScript that does not compile fails its test alone, and the next test's mocks"
			+ " answer")
	void spring_script() {
		failedAlone(TestKit.run(SpringScript.class));
	}
}
