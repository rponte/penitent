package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

import com.zaxxer.hikari.HikariDataSource;

/**
 * {@link PlsqlFeature#FOLLOW_SYNONYMS_ON_ERROR} off (#394): a name that does not resolve fails with the generic
 * message and a hint, with no query of {@code ALL_SYNONYMS}, for calls and {@code validate}, routines and types; what
 * takes no such query, a name with {@code @link} written in it, is refused as before. On, the messages of #75.
 */
class FollowSynonymsFeatureTest extends OracleIntegrationTest {

	private static final String HINT = ". If it is a synonym, enable PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR"
			+ " (penitent.features.follow-synonyms-on-error) to have Penitent say where it points";

	private static final PlsqlSettings OFF = PlsqlSettings.defaults()
			.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false);

	private static final PlsqlSettings ON = PlsqlSettings.defaults()
			.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, true);

	@PlsqlPackage("NEVER_THERE_PKG")
	interface Typo {
		BigDecimal answer();
	}

	@PlsqlSchema
	interface StandaloneTypo {
		@PlsqlRoutine("NEVER_THERE_FN")
		BigDecimal answer();
	}

	@PlsqlPackage("BROKEN_PKG_SYN")
	interface Dangling {
		BigDecimal answer();
	}

	@PlsqlPackage("BROKEN_PUB_SYN")
	interface DanglingPublic {
		BigDecimal answer();
	}

	@PlsqlPackage("CYCLE_SYN_A")
	interface Cycle {
		BigDecimal answer();
	}

	@PlsqlPackage("REMOTE_PKG_SYN")
	interface Remote {
		BigDecimal answer();
	}

	@PlsqlSchema
	interface RemoteStandalone {
		@PlsqlRoutine("REMOTE_FN_SYN")
		BigDecimal answer();
	}

	/** Every routine of the interface resolved at once, as a standalone routine's are. */
	@PlsqlSchema
	interface StandaloneByName {
		BigDecimal remoteFnSyn();

		int fixtureStandaloneFunction(int value);
	}

	@PlsqlPackage("SOME_PKG@PENITENT_NO_SUCH_LINK")
	interface AtLink {
		BigDecimal answer();
	}

	@PlsqlPackage("FIXTURE_OWNER_PUBLIC")
	interface Found {
		BigDecimal constant();

		BigDecimal noSuchRoutine();
	}

	@PlsqlType("NEVER_THERE_T")
	public record Missing(String street) {
	}

	@PlsqlType("BROKEN_TYPE_SYN")
	public record Address(String street) {
	}

	@PlsqlType("REMOTE_TYPE_SYN")
	public record RemoteAddress(String street) {
	}

	public record Rec(BigDecimal id) {
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :value.street; end;")
		String missing(Missing value);

		@PlsqlBlock("begin :result := :address.street; end;")
		String broken(Address address);

		@PlsqlBlock("begin :result := :address.street; end;")
		String remote(RemoteAddress address);

		@PlsqlBlock("begin :result := :value.id; end;")
		BigDecimal throughPackage(@PlsqlType("BROKEN_PKG_SYN.REC_T") Rec value);
	}

	private final QueryCounter counter = new QueryCounter(DATA_SOURCE);

	/** What the call throws, a mapping error, and how many queries of {@code ALL_SYNONYMS} it took. */
	private record Outcome(String message, long synonymQueries) {
	}

	private <T> Outcome outcome(Class<T> type, PlsqlSettings settings, Consumer<T> call) {
		T proxy = PlsqlPackages.create(type, counter.dataSource(), settings);
		counter.reset();
		Throwable thrown = catchThrowable(() -> call.accept(proxy));
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return new Outcome(thrown.getMessage(), synonymQueries());
	}

	private long synonymQueries() {
		return counter.statements().stream().filter(sql -> sql.toLowerCase().contains("all_synonyms")).count();
	}

	@Nested
	@DisplayName("Off: the generic message, a hint, and no query of ALL_SYNONYMS")
	class Off {

		@Test
		@DisplayName("a package that is not there")
		void typo() {
			Outcome outcome = outcome(Typo.class, OFF, Typo::answer);
			assertThat(outcome.message()).endsWith(
					".NEVER_THERE_PKG does not exist or is not visible to this user" + HINT);
			assertThat(outcome.synonymQueries()).isZero();
		}

		@Test
		@DisplayName("a standalone routine that is not there")
		void standalone_typo() {
			Outcome outcome = outcome(StandaloneTypo.class, OFF, StandaloneTypo::answer);
			assertThat(outcome.message()).endsWith(".NEVER_THERE_FN does not exist or is not visible to this user"
					+ " (@PlsqlSchema maps the functions and procedures outside a package)" + HINT);
			assertThat(outcome.synonymQueries()).isZero();
		}

		@Test
		@DisplayName("a synonym of a name that is not there, private or public, and a cycle: as a name not there")
		void broken_synonyms() {
			for (Outcome outcome : new Outcome[] { outcome(Dangling.class, OFF, Dangling::answer),
					outcome(DanglingPublic.class, OFF, DanglingPublic::answer),
					outcome(Cycle.class, OFF, Cycle::answer) }) {
				assertThat(outcome.message()).contains("does not exist or is not visible to this user" + HINT)
						.doesNotContain("is a synonym of").doesNotContain("cycle");
				assertThat(outcome.synonymQueries()).isZero();
			}
		}

		@Test
		@DisplayName("a synonym of another database's object Oracle did not reach: as a name not there")
		void remote_synonym() {
			for (Outcome outcome : new Outcome[] { outcome(Remote.class, OFF, Remote::answer),
					outcome(RemoteStandalone.class, OFF, RemoteStandalone::answer) }) {
				assertThat(outcome.message()).contains("does not exist or is not visible to this user")
						.endsWith(HINT).doesNotContain("database of link");
				assertThat(outcome.synonymQueries()).isZero();
			}
		}

		@Test
		@DisplayName("every routine of the interface resolved at once: the one not there fails, the other is called")
		void resolved_at_once() {
			StandaloneByName byName = PlsqlPackages.create(StandaloneByName.class, counter.dataSource(), OFF);
			counter.reset();
			Throwable thrown = catchThrowable(byName::remoteFnSyn);
			assertThat(thrown).isInstanceOf(PlsqlMappingException.class).hasMessageEndingWith(HINT);
			assertThat(synonymQueries()).isZero();
			assertThat(byName.fixtureStandaloneFunction(1)).as("the other routine of the interface").isNotZero();
		}

		@Test
		@DisplayName("validate fails as the call does, with no query of ALL_SYNONYMS either")
		void validated() {
			Outcome call = outcome(Dangling.class, OFF, Dangling::answer);
			Outcome validated = outcome(Dangling.class, OFF, PlsqlPackages::validate);
			// validate names the interface before the method, as for every error it finds
			assertThat(validated.message()).isEqualTo(Dangling.class.getName() + "." + call.message());
			assertThat(validated.synonymQueries()).isZero();
		}

		@Test
		@DisplayName("each call fails alike, and queries nothing on the second either")
		void again() {
			Dangling proxy = PlsqlPackages.create(Dangling.class, counter.dataSource(), OFF);
			String first = catchThrowable(proxy::answer).getMessage();
			counter.reset();
			assertThat(catchThrowable(proxy::answer)).hasMessage(first);
			assertThat(synonymQueries()).isZero();
		}

		@Test
		@DisplayName("a name with @link written in it: still refused naming the link, which takes no query")
		void at_link() {
			Outcome outcome = outcome(AtLink.class, OFF, AtLink::answer);
			assertThat(outcome.message()).contains("package SOME_PKG@PENITENT_NO_SUCH_LINK names a database link,"
					+ " which Penitent does not follow").doesNotContain(HINT);
			assertThat(outcome.synonymQueries()).isZero();
		}

		@Test
		@DisplayName("a name that resolves, with a routine not there: the routines it has, no hint")
		void resolved_name() {
			Outcome outcome = outcome(Found.class, OFF, Found::noSuchRoutine);
			assertThat(outcome.message()).contains("does not exist. Available:").doesNotContain(HINT);
			assertThat(outcome.synonymQueries()).isZero();
			assertThat(PlsqlPackages.create(Found.class, DATA_SOURCE, OFF).constant()).isNotNull();
		}

		@Test
		@DisplayName("a type a block declares: not there, a synonym of a name not there, of another database's")
		void types() {
			for (Outcome outcome : new Outcome[] { outcome(Blocks.class, OFF, b -> b.missing(new Missing("x"))),
					outcome(Blocks.class, OFF, b -> b.broken(new Address("x"))),
					outcome(Blocks.class, OFF, b -> b.remote(new RemoteAddress("x"))) }) {
				assertThat(outcome.message())
						.contains("does not exist, has no attributes, or is not visible to this user" + HINT)
						.doesNotContain("is a synonym of");
				assertThat(outcome.synonymQueries()).isZero();
			}
		}

		@Test
		@DisplayName("a package's type, through the package's synonym of a name not there")
		void package_type() {
			Outcome outcome = outcome(Blocks.class, OFF, b -> b.throughPackage(new Rec(BigDecimal.ONE)));
			assertThat(outcome.message()).endsWith(HINT).doesNotContain("is a synonym of");
			assertThat(outcome.synonymQueries()).isZero();
		}

		@Test
		@DisplayName("a view of the proxy keeps the feature")
		void view() throws Exception {
			Dangling proxy = PlsqlPackages.create(Dangling.class, counter.dataSource(), OFF);
			try (java.sql.Connection connection = counter.dataSource().getConnection()) {
				Dangling view = PlsqlPackages.using(proxy, connection);
				counter.reset();
				assertThat(catchThrowable(view::answer)).hasMessageEndingWith(HINT);
				assertThat(synonymQueries()).isZero();
			}
		}
	}

	@Nested
	@DisplayName("On, set or by default: the messages of #75, no hint")
	class On {

		@Test
		@DisplayName("a synonym of a name that is not there: where it points")
		void broken_synonym() {
			for (PlsqlSettings settings : new PlsqlSettings[] { ON, PlsqlSettings.defaults() }) {
				Outcome outcome = outcome(Dangling.class, settings, Dangling::answer);
				assertThat(outcome.message())
						.contains("package BROKEN_PKG_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_PKG")
						.doesNotContain(HINT);
				assertThat(outcome.synonymQueries()).isEqualTo(2);
			}
		}

		@Test
		@DisplayName("a package that is not there, not a synonym: the generic message, no hint")
		void typo() {
			Outcome outcome = outcome(Typo.class, ON, Typo::answer);
			assertThat(outcome.message()).endsWith("does not exist or is not visible to this user");
			assertThat(outcome.synonymQueries()).isEqualTo(1);
		}

		@Test
		@DisplayName("a type that is not there: the generic message, no hint")
		void type() {
			Outcome outcome = outcome(Blocks.class, ON, b -> b.missing(new Missing("x")));
			assertThat(outcome.message()).endsWith("does not exist, has no attributes, or is not visible to this user");
			assertThat(outcome.synonymQueries()).isEqualTo(1);
		}
	}

	/** Connections that compare linguistically, as {@code NLS_LANGUAGE} sets of its own (#253). */
	private static final HikariDataSource LINGUISTIC = linguistic();

	private static HikariDataSource linguistic() {
		HikariDataSource pool = newPool();
		pool.setConnectionInitSql("ALTER SESSION SET NLS_COMP = LINGUISTIC NLS_SORT = WEST_EUROPEAN");
		return pool;
	}

	@AfterAll
	static void closeLinguistic() {
		LINGUISTIC.close();
	}

	private static String nls(Connection connection) throws SQLException {
		try (Statement statement = connection.createStatement();
				ResultSet rs = statement.executeQuery("select listagg(parameter || '=' || value, ' ')"
						+ " within group (order by parameter) from nls_session_parameters")) {
			rs.next();
			return rs.getString(1);
		}
	}

	/**
	 * Before 19c, {@code ALL_SYNONYMS} read about 660,000 blocks a query on 12.2 in a session that compares
	 * linguistically, against about 42,000 in binary (#393); it is read in binary there, the session's NLS put back
	 * (#415). {@code ALTER SESSION} commits nothing, as Oracle documents it.
	 */
	@Nested
	@DisplayName("On, in a session that compares linguistically (#415)")
	class Linguistic {

		@Test
		@DisplayName("a synonym of a name that is not there: the message of a binary session, the session's NLS as it was")
		void same_message() throws SQLException {
			String binary = outcome(Dangling.class, ON, Dangling::answer).message();
			try (Connection connection = LINGUISTIC.getConnection()) {
				String before = nls(connection);
				Dangling proxy = PlsqlPackages.using(PlsqlPackages.create(Dangling.class, LINGUISTIC, ON), connection);

				assertThat(catchThrowable(proxy::answer)).isInstanceOf(PlsqlMappingException.class).hasMessage(binary);
				assertThat(nls(connection)).isEqualTo(before);
			}
		}

		@Test
		@DisplayName("the failing call commits nothing: a row inserted before it is gone after a rollback")
		void commits_nothing() throws SQLException {
			try (Connection connection = LINGUISTIC.getConnection()) {
				connection.setAutoCommit(false);
				try {
					try (Statement insert = connection.createStatement()) {
						insert.executeUpdate("insert into broken_a_table (id) values (415)");
					}
					Dangling proxy = PlsqlPackages.using(PlsqlPackages.create(Dangling.class, LINGUISTIC, ON),
							connection);
					assertThat(catchThrowable(proxy::answer)).isInstanceOf(PlsqlMappingException.class);
				} finally {
					connection.rollback();
					connection.setAutoCommit(true);
				}
				try (Statement count = connection.createStatement();
						ResultSet rs = count.executeQuery("select count(*) from broken_a_table where id = 415")) {
					rs.next();
					assertThat(rs.getInt(1)).isZero();
				}
			}
		}

		@Test
		@DisplayName("following the synonym reads under 200,000 blocks, where 12.2 read about 1.3 million for its two"
				+ " queries")
		void cost() throws SQLException {
			try (DictionaryProfiler profiler = new DictionaryProfiler(LINGUISTIC, adminConnection())) {
				long before = profiler.statistic("session logical reads");
				assumeTrue(before >= 0, "the session's statistics cannot be read here");
				Dangling proxy = PlsqlPackages.create(Dangling.class, profiler.dataSource(), ON);

				assertThat(catchThrowable(proxy::answer)).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("is a synonym of");
				assertThat(profiler.statistic("session logical reads") - before).as("blocks read")
						.isLessThan(200_000);
			}
		}
	}
}
