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

	private static final String NOT_FOLLOWED = " in the database of link PENITENT_NO_SUCH_LINK, which Penitent does"
			+ " not follow";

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
