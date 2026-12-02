package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackages;

/**
 * Describing routines in a session that compares linguistically (#253): {@code NLS_COMP = LINGUISTIC} with a
 * linguistic {@code NLS_SORT}, which {@code NLS_LANGUAGE} sets on its own, or with a sort that ignores case. On Oracle
 * 21c the query that describes a routine's arguments failed there with {@code ORA-00600}, and closed the connection.
 *
 * <p>Each interface goes through a part of what the dictionary is asked: package routines, overloads, stand-alone
 * routines through synonyms, {@code OUT} parameters, object types, PL/SQL records, {@code %ROWTYPE}, collections, quoted
 * and dotted names, and a block's types in another schema. Some of them hold a method that does not fit on purpose, so
 * the test does not expect {@code validate} to pass: it expects what it gives in a session that compares in binary,
 * the same success or the same refusal.
 */
class LinguisticSessionTest extends OracleIntegrationTest {

	/** As an application sets it, one after the other: the language sets the sort of its own, here WEST_EUROPEAN. */
	private static final HikariDataSource LANGUAGE = withSession("""
			BEGIN
				EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_COMP = LINGUISTIC';
				EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_SORT = BINARY';
				EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_LANGUAGE = ''BRAZILIAN PORTUGUESE''';
			END;""");
	private static final HikariDataSource WEST_EUROPEAN = withSession(
			"ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
	private static final HikariDataSource CASE_INSENSITIVE = withSession(
			"ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = BINARY_CI");

	private static final List<Class<?>> INTERFACES = List.of(ScalarsTest.Scalars.class,
			OverloadingTest.Overload.class, StandaloneResolutionTest.Legacy.class, OutParametersTest.Outputs.class,
			ObjectTypesTest.Composites.class, RecordAndRowtypeTest.Composites.class, CollectionsTest.Composites.class,
			CollectionsTest.Shapes.class, TimeZoneTest.TimeZones.class, QuotedTypeNamesTest.Quoted.class,
			QuotedTypeNamesTest.MixedPackage.class, DotsInTypeNamesTest.OddNames.class,
			DotsInTypeNamesTest.DotPackage.class);

	@AfterAll
	static void close() {
		LANGUAGE.close();
		WEST_EUROPEAN.close();
		CASE_INSENSITIVE.close();
	}

	static Stream<Arguments> validations() {
		return Stream.of(sessions()).flatMap(session -> INTERFACES.stream()
				.map(type -> Arguments.of(session.get()[0], type.getEnclosingClass().getSimpleName() + "."
						+ type.getSimpleName(), type)));
	}

	private static Arguments[] sessions() {
		return new Arguments[] { Arguments.of("NLS_LANGUAGE = BRAZILIAN PORTUGUESE, after NLS_SORT = BINARY"),
				Arguments.of("NLS_SORT = WEST_EUROPEAN"), Arguments.of("NLS_SORT = BINARY_CI") };
	}

	private static DataSource pool(String session) {
		if (session.startsWith("NLS_LANGUAGE")) {
			return LANGUAGE;
		}
		return session.contains("WEST_EUROPEAN") ? WEST_EUROPEAN : CASE_INSENSITIVE;
	}

	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("validations")
	@DisplayName("validate gives what it gives in a session that compares in binary")
	void validate(String session, String name, Class<?> type) {
		String expected = outcome(type, DATA_SOURCE, LinguisticSessionTest::validate);

		assertThat(outcome(type, pool(session), LinguisticSessionTest::validate)).isEqualTo(expected);
	}

	static Stream<String> sessionNames() {
		return Stream.of(sessions()).map(session -> (String) session.get()[0]);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("sessionNames")
	@DisplayName("a call of a package's function")
	void call(String session) {
		ScalarsTest.Scalars scalars = PlsqlPackages.create(ScalarsTest.Scalars.class, pool(session));

		assertThat(scalars.plus(BigDecimal.ONE, BigDecimal.valueOf(2))).isEqualByComparingTo("3");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("sessionNames")
	@DisplayName("a call of a block whose type is named through a synonym in another schema")
	void block(String session) {
		BlockTypesElsewhereTest.Blocks blocks = PlsqlPackages.create(BlockTypesElsewhereTest.Blocks.class,
				pool(session));

		assertThat(blocks.streetOfSynonym(new BlockTypesElsewhereTest.Address("A", 1))).isEqualTo("A");
	}

	/** What {@code action} gives on a new proxy: {@code ok}, or the exception, its type and its message. */
	private static <T> String outcome(Class<T> type, DataSource dataSource, Function<T, Object> action) {
		try {
			action.apply(PlsqlPackages.create(type, dataSource));
			return "ok";
		} catch (RuntimeException e) {
			return e.getClass().getName() + ": " + e.getMessage();
		}
	}

	private static Object validate(Object proxy) {
		PlsqlPackages.validate(proxy);
		return null;
	}

	private static HikariDataSource withSession(String initSql) {
		HikariDataSource pool = newPool();
		pool.setConnectionInitSql(initSql);
		return pool;
	}
}
