package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A name behind a database link, which Penitent does not follow (#75): a synonym of an object of another database, or
 * a name with {@code @link} written in it. Before, every one failed as if it were not there, "does not exist or is not
 * visible to this user", by {@code validate} and by the call alike. Calling through the link is #391.
 */
class DbLinkRefusalTest extends OracleIntegrationTest {

	private static final String NOT_FOLLOWED = " in the database of link " + linkAsStored("PENITENT_NO_SUCH_LINK")
			+ ", which Penitent does not follow";

	/**
	 * {@code link} as the dictionary holds a link a synonym names without a domain: with the local database's domain,
	 * which Oracle appends, as {@code PENITENT_NO_SUCH_LINK.LOCALDOMAIN} where the global name is
	 * {@code ORCLPDB1.LOCALDOMAIN} (#397); as it is where the global name has no domain, as in Oracle's Free images.
	 */
	static String linkAsStored(String link) {
		try (java.sql.Connection connection = DATA_SOURCE.getConnection();
				java.sql.Statement statement = connection.createStatement();
				java.sql.ResultSet rows = statement.executeQuery("SELECT GLOBAL_NAME FROM GLOBAL_NAME")) {
			rows.next();
			String global = rows.getString(1);
			int dot = global.indexOf('.');
			return dot < 0 ? link : link + global.substring(dot);
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@PlsqlPackage("REMOTE_PKG_SYN")
	interface Remote {
		BigDecimal answer();
	}

	@PlsqlPackage("REMOTE_CHAIN_SYN")
	interface Chain {
		BigDecimal answer();
	}

	@PlsqlPackage("REMOTE_PUB_SYN")
	interface Public {
		BigDecimal answer();
	}

	@PlsqlSchema
	interface Standalone {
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

	@PlsqlSchema
	interface StandaloneAtLink {
		@PlsqlRoutine("SOME_FN@PENITENT_NO_SUCH_LINK")
		BigDecimal answer();
	}

	@PlsqlType("REMOTE_TYPE_SYN")
	public record Address(String street) {
	}

	public record Rec(BigDecimal id) {
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :address.street; end;")
		String streetOf(Address address);

		@PlsqlBlock("begin :result := :value.id; end;")
		BigDecimal idOf(@PlsqlType("REMOTE_PKG_SYN.REC_T") Rec value);
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	@Nested
	@DisplayName("A package or a routine: refused saying where it is, not as if it were not there")
	class Routines {

		@Test
		@DisplayName("a private synonym of a package")
		void private_synonym() {
			assertThat(refusal(PlsqlPackages.create(Remote.class, DATA_SOURCE)::answer))
					.contains("package REMOTE_PKG_SYN is a synonym of REMOTE_OWNER.SOME_PKG" + NOT_FOLLOWED)
					.contains("@PlsqlBlock")
					.doesNotContain("does not exist");
		}

		@Test
		@DisplayName("a synonym of that synonym, and a public synonym")
		void chain_and_public() {
			assertThat(refusal(PlsqlPackages.create(Chain.class, DATA_SOURCE)::answer))
					.contains("package REMOTE_CHAIN_SYN is a synonym of REMOTE_OWNER.SOME_PKG" + NOT_FOLLOWED);
			assertThat(refusal(PlsqlPackages.create(Public.class, DATA_SOURCE)::answer))
					.contains("package REMOTE_PUB_SYN is a synonym of REMOTE_OWNER.SOME_PKG" + NOT_FOLLOWED);
		}

		@Test
		@DisplayName("a standalone routine's synonym, named in @PlsqlRoutine or by the method's name")
		void standalone() {
			assertThat(refusal(PlsqlPackages.create(Standalone.class, DATA_SOURCE)::answer))
					.contains("standalone routine REMOTE_FN_SYN is a synonym of REMOTE_OWNER.SOME_FN" + NOT_FOLLOWED);
			StandaloneByName byName = PlsqlPackages.create(StandaloneByName.class, DATA_SOURCE);
			assertThat(refusal(byName::remoteFnSyn))
					.contains("standalone routine REMOTE_FN_SYN is a synonym of REMOTE_OWNER.SOME_FN" + NOT_FOLLOWED);
			assertThat(byName.fixtureStandaloneFunction(1)).as("the other routine of the interface").isNotZero();
		}

		@Test
		@DisplayName("a name with @link written in the annotation")
		void at_link() {
			assertThat(refusal(PlsqlPackages.create(AtLink.class, DATA_SOURCE)::answer))
					.contains("package SOME_PKG@PENITENT_NO_SUCH_LINK names a database link, which Penitent does not"
							+ " follow");
			assertThat(refusal(PlsqlPackages.create(StandaloneAtLink.class, DATA_SOURCE)::answer))
					.contains("standalone routine SOME_FN@PENITENT_NO_SUCH_LINK names a database link");
		}

		@Test
		@DisplayName("validate refuses it alike")
		void validated() {
			assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(Remote.class, DATA_SOURCE)))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("package REMOTE_PKG_SYN is a synonym of REMOTE_OWNER.SOME_PKG" + NOT_FOLLOWED);
		}
	}

	@Nested
	@DisplayName("A type a block declares: refused saying where it is")
	class Types {

		final Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

		@Test
		@DisplayName("an OBJECT type's synonym, on the class")
		void object_type() {
			assertThat(refusal(() -> blocks.streetOf(new Address("x"))))
					.contains("type REMOTE_TYPE_SYN is a synonym of REMOTE_OWNER.SOME_T" + NOT_FOLLOWED)
					.doesNotContain("does not exist");
		}

		@Test
		@DisplayName("a package's type, through the package's synonym")
		void package_type() {
			assertThat(refusal(() -> blocks.idOf(new Rec(BigDecimal.ONE))))
					.contains("REMOTE_PKG_SYN is a synonym of REMOTE_OWNER.SOME_PKG" + NOT_FOLLOWED);
		}
	}

	/**
	 * What the refusal costs: {@code ALL_SYNONYMS} is read only for a name that did not resolve, one query a synonym
	 * followed, private and public at once, and the name is not resolved twice on the way to its error. Before, a
	 * package that is not there took four, and a cycle of synonyms sixteen steps of two.
	 */
	@Nested
	@DisplayName("ALL_SYNONYMS read once a synonym followed, only for a name that did not resolve")
	class Cost {

		@PlsqlPackage("NEVER_THERE_PKG")
		interface Typo {
			BigDecimal answer();
		}

		@PlsqlSchema
		interface StandaloneTypo {
			@PlsqlRoutine("NEVER_THERE_FN")
			BigDecimal answer();
		}

		@PlsqlPackage("CYCLE_SYN_A")
		interface Cycle {
			BigDecimal answer();
		}

		@PlsqlPackage("FIXTURE_OWNER_PUBLIC")
		interface Found {
			BigDecimal constant();
		}

		@PlsqlType("NEVER_THERE_T")
		public record Missing(String street) {
		}

		interface MissingType {
			@PlsqlBlock("begin :result := :value.street; end;")
			String streetOf(Missing value);
		}

		private final QueryCounter counter = new QueryCounter(DATA_SOURCE);

		private long synonymQueries(Class<?> type, java.util.function.Consumer<Object> call) {
			Object proxy = PlsqlPackages.create(type, counter.dataSource());
			counter.reset();
			catchThrowable(() -> call.accept(proxy));
			return counter.statements().stream().filter(sql -> sql.toLowerCase().contains("all_synonyms")).count();
		}

		@Test
		@DisplayName("a package or a standalone routine that is not there: one")
		void typo() {
			assertThat(synonymQueries(Typo.class, p -> ((Typo) p).answer())).isEqualTo(1);
			assertThat(synonymQueries(StandaloneTypo.class, p -> ((StandaloneTypo) p).answer())).isEqualTo(1);
			assertThat(synonymQueries(Typo.class, p -> PlsqlPackages.validate(p))).isEqualTo(1);
		}

		@Test
		@DisplayName("a synonym of another database's object, private or public: one; a synonym of it: two")
		void through_a_link() {
			assertThat(synonymQueries(Remote.class, p -> ((Remote) p).answer())).isEqualTo(1);
			assertThat(synonymQueries(Public.class, p -> ((Public) p).answer())).isEqualTo(1);
			assertThat(synonymQueries(Chain.class, p -> ((Chain) p).answer())).isEqualTo(2);
		}

		@Test
		@DisplayName("a cycle of synonyms: stops where it started, two")
		void cycle() {
			assertThat(synonymQueries(Cycle.class, p -> ((Cycle) p).answer())).isEqualTo(2);
		}

		@PlsqlPackage("BROKEN_PKG_SYN")
		interface Dangling {
			BigDecimal answer();
		}

		@Test
		@DisplayName("a synonym of this database of a name that is not there: two, the synonym and the name it points to")
		void dangling() {
			assertThat(synonymQueries(Dangling.class, p -> ((Dangling) p).answer())).isEqualTo(2);
		}

		@Test
		@DisplayName("a type a block declares that is not there: one")
		void type() {
			assertThat(synonymQueries(MissingType.class, p -> ((MissingType) p).streetOf(new Missing("x"))))
					.isEqualTo(1);
		}

		@Test
		@DisplayName("a name that resolves: none")
		void found() {
			assertThat(synonymQueries(Found.class, p -> ((Found) p).constant())).isZero();
		}
	}

	/**
	 * Through a link that exists: one to this same database, as another user, which the Oracle Free and XE images
	 * allow. Not on the Autonomous images, where a link goes through {@code DBMS_CLOUD_ADMIN}.
	 */
	@Nested
	@DisplayName("Through a link that exists, to this same database")
	class Loopback {

		@PlsqlPackage("LOOP_OWNER_PKG")
		interface Owner {
			BigDecimal constant();
		}

		interface WayOut {
			@PlsqlBlock("begin :result := loop_owner_pkg.constant; end;")
			BigDecimal constant();
		}

		private void link() throws SQLException {
			assumeTrue(DATABASE_IMAGE.startsWith("gvenzl/"), "a link to the same database, on Oracle Free and XE");
			try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
				statement.execute("GRANT CREATE DATABASE LINK TO " + OracleUnderTest.USER);
			}
			try (Connection connection = DATA_SOURCE.getConnection();
					Statement statement = connection.createStatement()) {
				String service = connection.getMetaData().getURL().replaceAll(".*/", "");
				try {
					statement.execute("CREATE DATABASE LINK penitent_loop CONNECT TO penitent_it_core_owner"
							+ " IDENTIFIED BY \"" + OracleUnderTest.PASSWORD + "\" USING '//localhost:1521/" + service
							+ "'");
				} catch (SQLException e) {
					if (e.getErrorCode() != 2011) { // already there
						throw e;
					}
				}
				statement.execute("CREATE OR REPLACE SYNONYM loop_owner_pkg FOR"
						+ " penitent_it_core_owner.fixture_of_owner@penitent_loop");
			}
		}

		@Test
		@DisplayName("refused naming the link, and called from a block, as the message says")
		void loopback() throws SQLException {
			link();
			assertThat(refusal(PlsqlPackages.create(Owner.class, DATA_SOURCE)::constant))
					.contains("package LOOP_OWNER_PKG is a synonym of PENITENT_IT_CORE_OWNER.FIXTURE_OF_OWNER in the"
							+ " database of link PENITENT_LOOP");
			assertThat(PlsqlPackages.create(WayOut.class, DATA_SOURCE).constant()).isEqualByComparingTo("42");
		}
	}
}
