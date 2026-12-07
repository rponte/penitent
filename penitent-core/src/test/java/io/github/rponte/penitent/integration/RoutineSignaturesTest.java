package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.RoutineSignatures;

/**
 * The signatures of a package interface's routines are read in one query, on the first call of any of its methods,
 * and kept while the proxy lives (#169). Each method is still described and checked when it is first used, so a
 * method that does not fit fails only when it is called. A spec changed after they were read fails the first call
 * of a method it affects, without running it, and the next call uses the new signature.
 */
class RoutineSignaturesTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_SCALARS")
	interface WithAMethodThatDoesNotFit {
		BigDecimal plus(BigDecimal a, BigDecimal b);

		@PlsqlRoutine("NO_SUCH_ROUTINE")
		BigDecimal missing(BigDecimal value);
	}

	@PlsqlPackage("SIG_CHANGED")
	interface Changed {
		BigDecimal f(BigDecimal pA);

		BigDecimal g(BigDecimal pA, BigDecimal pB);
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static long argumentQueries(QueryCounter counter) {
		return counter.statements().stream().filter(s -> s.toLowerCase(Locale.ROOT).contains("all_arguments")).count();
	}

	@Test
	@DisplayName("after the first call of one method, the first call of another reads nothing from the dictionary")
	void read_once_for_the_interface() {
		QueryCounter counter = new QueryCounter(DATA_SOURCE);
		ScalarsTest.Scalars scalars = PlsqlPackages.create(ScalarsTest.Scalars.class, counter.dataSource());
		scalars.plus(BigDecimal.ONE, BigDecimal.ONE);
		counter.reset();

		assertThat(scalars.echoText("x")).isEqualTo("x");
		assertThat(scalars.echoInteger(7)).isEqualTo(7);

		assertThat(counter.dictionaryQueries()).isZero();
	}

	@Test
	@DisplayName("a method that does not fit fails only when it is called, and the others work")
	void a_method_that_does_not_fit() {
		WithAMethodThatDoesNotFit proxy = PlsqlPackages.create(WithAMethodThatDoesNotFit.class, DATA_SOURCE);

		assertThat(proxy.plus(BigDecimal.ONE, BigDecimal.ONE)).isEqualByComparingTo("2");
		assertThatThrownBy(() -> proxy.missing(BigDecimal.ONE)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NO_SUCH_ROUTINE does not exist. Available: ");
		assertThat(proxy.plus(BigDecimal.ONE, BigDecimal.TEN)).isEqualByComparingTo("11");
	}

	@Test
	@DisplayName("more routines than an IN list takes, 1000, are read in chunks")
	void more_than_1000_routines() {
		List<String> names = IntStream.rangeClosed(1, 1100).mapToObj(i -> String.format("F%04d", i)).toList();
		StringBuilder spec = new StringBuilder("CREATE OR REPLACE PACKAGE sig_many AS\n");
		names.forEach(n -> spec.append("FUNCTION ").append(n).append("(p_a NUMBER) RETURN NUMBER;\n"));
		ddl(spec.append("END;").toString());
		try (Connection c = DATA_SOURCE.getConnection()) {
			RoutineSignatures signatures = new Dictionary(c).signatures(OracleUnderTest.USER.toUpperCase(Locale.ROOT),
					"SIG_MANY", names);

			assertThat(names).allSatisfy(n -> assertThat(signatures.of(n)).isPresent());
			assertThat(signatures.of("F1100").orElseThrow().versions().values().iterator().next())
					.extracting(a -> a.name()).containsExactly(null, "P_A");
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		} finally {
			ddl("DROP PACKAGE sig_many");
		}
	}

	@Test
	@DisplayName("first calls of many methods at once: each right, and the signatures read at most once per thread")
	void concurrent_first_calls() throws Exception {
		QueryCounter counter = new QueryCounter(DATA_SOURCE);
		ScalarsTest.Scalars scalars = PlsqlPackages.create(ScalarsTest.Scalars.class, counter.dataSource());
		List<Function<ScalarsTest.Scalars, Object>> calls = List.of(s -> s.plus(BigDecimal.ONE, BigDecimal.ONE),
				s -> s.echoText("x"), s -> s.echoInteger(7), s -> s.echoLong(8L), s -> s.echoDouble(1.5),
				s -> s.constant(), s -> s.echoPrimitive(9), s -> s.booleanAsText(true));
		List<Object> expected = List.of(new BigDecimal("2"), "x", 7, 8L, 1.5, 42, 9, "Y");
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService threads = Executors.newFixedThreadPool(calls.size());
		try {
			List<Future<Object>> results = new ArrayList<>();
			for (Function<ScalarsTest.Scalars, Object> call : calls) {
				results.add(threads.submit(() -> {
					start.await();
					return call.apply(scalars);
				}));
			}
			start.countDown();
			for (int i = 0; i < calls.size(); i++) {
				Object result = results.get(i).get(60, TimeUnit.SECONDS);
				if (result instanceof BigDecimal number) {
					assertThat(number).isEqualByComparingTo((BigDecimal) expected.get(i));
				} else {
					assertThat(result).isEqualTo(expected.get(i));
				}
			}
		} finally {
			threads.shutdownNow();
		}
		assertThat(argumentQueries(counter)).isBetween(1L, (long) calls.size());

		counter.reset();
		scalars.echoEnum(ScalarsTest.Color.GREEN);
		scalars.textAsBoolean("Y");
		assertThat(counter.dictionaryQueries()).as("the methods not called yet read nothing").isZero();
	}

	@Test
	@DisplayName("a spec changed after the signatures were read fails a method's first call, which says so, and the next works")
	void spec_changed_after_the_read() {
		ddl("""
				CREATE OR REPLACE PACKAGE sig_changed AS
				  FUNCTION f(p_a NUMBER) RETURN NUMBER;
				  FUNCTION g(p_a NUMBER, p_b NUMBER) RETURN NUMBER;
				END;""", """
				CREATE OR REPLACE PACKAGE BODY sig_changed AS
				  FUNCTION f(p_a NUMBER) RETURN NUMBER IS BEGIN RETURN p_a; END;
				  FUNCTION g(p_a NUMBER, p_b NUMBER) RETURN NUMBER IS BEGIN RETURN p_a - p_b; END;
				END;""");
		try {
			Changed changed = PlsqlPackages.create(Changed.class, DATA_SOURCE);
			assertThat(changed.f(BigDecimal.ONE)).isEqualByComparingTo("1");

			// g's parameters renamed, as a deploy under the running application would do
			ddl("""
					CREATE OR REPLACE PACKAGE sig_changed AS
					  FUNCTION f(p_a NUMBER) RETURN NUMBER;
					  FUNCTION g(p_x NUMBER, p_y NUMBER) RETURN NUMBER;
					END;""", """
					CREATE OR REPLACE PACKAGE BODY sig_changed AS
					  FUNCTION f(p_a NUMBER) RETURN NUMBER IS BEGIN RETURN p_a; END;
					  FUNCTION g(p_x NUMBER, p_y NUMBER) RETURN NUMBER IS BEGIN RETURN p_x - p_y; END;
					END;""");

			assertThatThrownBy(() -> changed.g(BigDecimal.TEN, BigDecimal.ONE))
					.isInstanceOf(PlsqlExecutionException.class)
					.hasMessageContaining("SIG_CHANGED.G changed since this proxy described it, and was described again");
			assertThat(changed.g(BigDecimal.TEN, BigDecimal.ONE)).isEqualByComparingTo("9");
		} finally {
			ddl("DROP PACKAGE sig_changed");
		}
	}

	/** The number of {@code name}, of {@code type}, in the test schema, as {@code OBJECT_ID} gives it. */
	private static long objectNumber(String name, String type) {
		try (Connection c = DATA_SOURCE.getConnection();
				java.sql.PreparedStatement s = c.prepareStatement(
						"select object_id from user_objects where object_name = ? and object_type = ?")) {
			s.setString(1, name);
			s.setString(2, type);
			try (java.sql.ResultSet rs = s.executeQuery()) {
				rs.next();
				return rs.getLong(1);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static RoutineSignatures signatures(String packageName, List<String> names,
			java.util.Map<String, Long> numbers) {
		try (Connection c = DATA_SOURCE.getConnection()) {
			return new Dictionary(c).signatures(OracleUnderTest.USER.toUpperCase(Locale.ROOT), packageName, names,
					numbers);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static java.util.Map<String, Long> each(List<String> names, long number) {
		return names.stream().collect(java.util.stream.Collectors.toMap(n -> n, n -> number));
	}

	@Test
	@DisplayName("by the package's number, the signatures are the same as by its name: overloads, OUTs, no arguments")
	void by_the_package_number() {
		ddl("""
				CREATE OR REPLACE PACKAGE sig_by_number AS
				  FUNCTION f(p_a NUMBER) RETURN NUMBER;
				  FUNCTION f(p_a VARCHAR2, p_b DATE) RETURN NUMBER;
				  PROCEDURE p(p_a NUMBER, p_b OUT VARCHAR2);
				  FUNCTION g RETURN NUMBER;
				  PROCEDURE none;
				END;""");
		try {
			List<String> names = List.of("F", "P", "G", "NONE", "NO_SUCH_ROUTINE");
			long number = objectNumber("SIG_BY_NUMBER", "PACKAGE");

			RoutineSignatures byName = signatures("SIG_BY_NUMBER", names, java.util.Map.of());
			RoutineSignatures byNumber = signatures("SIG_BY_NUMBER", names, each(names, number));

			assertThat(names).allSatisfy(n -> assertThat(byNumber.of(n)).as(n).isEqualTo(byName.of(n)));
			assertThat(byNumber.of("F").orElseThrow().versions()).hasSize(2);
			assertThat(byNumber.of("G")).isPresent();
		} finally {
			ddl("DROP PACKAGE sig_by_number");
		}
	}

	@Test
	@DisplayName("by their own numbers, the signatures of standalone routines are the same as by their names")
	void by_the_standalone_numbers() {
		ddl("CREATE OR REPLACE FUNCTION sig_fn_a(p_a NUMBER, p_b VARCHAR2) RETURN NUMBER IS BEGIN RETURN p_a; END;",
				"CREATE OR REPLACE PROCEDURE sig_proc_b(p_a DATE, p_b OUT NUMBER) IS BEGIN p_b := 1; END;");
		try {
			List<String> names = List.of("SIG_FN_A", "SIG_PROC_B");
			java.util.Map<String, Long> numbers = java.util.Map.of("SIG_FN_A", objectNumber("SIG_FN_A", "FUNCTION"),
					"SIG_PROC_B", objectNumber("SIG_PROC_B", "PROCEDURE"));

			RoutineSignatures byName = signatures(null, names, java.util.Map.of());
			RoutineSignatures byNumber = signatures(null, names, numbers);

			assertThat(names).allSatisfy(n -> {
				assertThat(byNumber.of(n)).as(n).isPresent();
				assertThat(byNumber.of(n)).as(n).isEqualTo(byName.of(n));
			});
		} finally {
			ddl("DROP FUNCTION sig_fn_a", "DROP PROCEDURE sig_proc_b");
		}
	}

	@Test
	@DisplayName("a package's number from before it was dropped lists it as it is now, or nothing, never another's")
	void a_number_from_before_a_drop() {
		ddl("CREATE OR REPLACE PACKAGE sig_dropped AS FUNCTION f(p_a NUMBER) RETURN NUMBER; END;");
		try {
			long before = objectNumber("SIG_DROPPED", "PACKAGE");
			// Oracle may give the number to the package created again, or to another object
			ddl("DROP PACKAGE sig_dropped",
					"CREATE OR REPLACE PACKAGE sig_other AS FUNCTION f(p_a NUMBER, p_b DATE) RETURN NUMBER; END;",
					"CREATE OR REPLACE PACKAGE sig_dropped AS FUNCTION f(p_a NUMBER, p_b NUMBER) RETURN NUMBER; END;");

			RoutineSignatures byOldNumber = signatures("SIG_DROPPED", List.of("F"), each(List.of("F"), before));
			RoutineSignatures byName = signatures("SIG_DROPPED", List.of("F"), java.util.Map.of());

			assertThat(byName.of("F")).isPresent();
			assertThat(byOldNumber.isEmpty() || byOldNumber.of("F").equals(byName.of("F")))
					.as("by %d: %s; by name: %s", before, byOldNumber.of("F"), byName.of("F")).isTrue();
		} finally {
			ddl("DROP PACKAGE sig_dropped", "DROP PACKAGE sig_other");
		}
	}

	@PlsqlPackage("SIG_RECREATED")
	interface Recreated {
		BigDecimal f(BigDecimal pA, BigDecimal pB);
	}

	@Test
	@DisplayName("a package dropped and created again after its name was resolved is still described, by its name")
	void a_package_recreated_after_its_name_was_resolved() {
		ddl("CREATE OR REPLACE PACKAGE sig_recreated AS FUNCTION f(p_a NUMBER, p_b NUMBER) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY sig_recreated AS FUNCTION f(p_a NUMBER, p_b NUMBER) RETURN NUMBER IS"
						+ " BEGIN RETURN p_a + p_b; END; END;");
		try {
			Recreated proxy = PlsqlPackages.create(Recreated.class, DATA_SOURCE);
			// resolves the name, and keeps the package's number, without reading the signatures: none exist yet
			ddl("CREATE OR REPLACE PACKAGE sig_recreated AS PROCEDURE other; END;");
			assertThatThrownBy(() -> proxy.f(BigDecimal.ONE, BigDecimal.TEN)).isInstanceOf(PlsqlMappingException.class);
			ddl("DROP PACKAGE sig_recreated",
					"CREATE OR REPLACE PACKAGE sig_recreated AS FUNCTION f(p_a NUMBER, p_b NUMBER) RETURN NUMBER; END;",
					"CREATE OR REPLACE PACKAGE BODY sig_recreated AS FUNCTION f(p_a NUMBER, p_b NUMBER) RETURN NUMBER IS"
							+ " BEGIN RETURN p_a * p_b; END; END;");

			assertThat(proxy.f(new BigDecimal("3"), new BigDecimal("4"))).isEqualByComparingTo("12");
		} finally {
			ddl("DROP PACKAGE sig_recreated");
		}
	}
}
